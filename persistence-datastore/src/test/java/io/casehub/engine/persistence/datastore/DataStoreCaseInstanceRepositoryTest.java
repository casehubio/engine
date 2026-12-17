/*
 * Copyright 2026-Present The Case Hub Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.casehub.engine.persistence.datastore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.casehub.api.context.CaseContext;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository;
import io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy;
import io.casehub.platform.api.data.memory.InMemoryDataStore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DataStoreCaseInstanceRepositoryTest {

  private static final String TENANT_A = "tenant-a";
  private static final String TENANT_B = "tenant-b";

  private InMemoryDataStore store;
  private DataStoreEventLogRepository eventLogRepo;
  private DataStoreCaseInstanceRepository repo;

  @BeforeEach
  void init() {
    store = new InMemoryDataStore();
    store.clear();
    eventLogRepo = new DataStoreEventLogRepository(store);
    repo = new DataStoreCaseInstanceRepository(store, eventLogRepo, null);
  }

  private CaseInstance newInstance(CaseStatus status) {
    CaseMetaModel meta = new CaseMetaModel();
    meta.setNamespace("ns");
    meta.setName("case");
    meta.setVersion("1.0");
    CaseInstance ci = new CaseInstance();
    ci.setCaseMetaModel(meta);
    ci.setUuid(UUID.randomUUID());
    ci.setState(status);
    ci.setCreatedAt(Instant.now());
    return ci;
  }

  private EventLog newEventLog(UUID caseId) {
    EventLog e = new EventLog();
    e.setCaseId(caseId);
    e.setEventType(CaseHubEventType.CASE_STARTED);
    e.setTimestamp(Instant.now());
    return e;
  }

  @Test
  void updateStateAndAppendEvent_appendsEvent() {
    CaseInstance ci = newInstance(CaseStatus.RUNNING);
    repo.save(ci, TENANT_A);

    EventLog event = newEventLog(ci.getUuid());
    ci.setState(CaseStatus.COMPLETED);
    repo.updateStateAndAppendEvent(ci, event, TENANT_A);

    assertThat(event.id).isPositive();
    EventLog found = eventLogRepo.findById(event.id, TENANT_A);
    assertThat(found).isNotNull();
    assertThat(found.getCaseId()).isEqualTo(ci.getUuid());
  }

  @Test
  void save_setsVersionToOne() {
    CaseInstance ci = newInstance(CaseStatus.RUNNING);
    repo.save(ci, TENANT_A);
    assertThat(ci.getVersion()).isEqualTo(1L);
  }

  @Test
  void update_incrementsVersion() {
    CaseInstance ci = newInstance(CaseStatus.RUNNING);
    repo.save(ci, TENANT_A);
    assertThat(ci.getVersion()).isEqualTo(1L);

    repo.update(ci, TENANT_A);
    assertThat(ci.getVersion()).isEqualTo(2L);
  }

  @Test
  void findNonTerminal_returnsActiveExcludesTerminal() {
    CaseInstance running = newInstance(CaseStatus.RUNNING);
    CaseInstance completed = newInstance(CaseStatus.COMPLETED);
    CaseInstance faulted = newInstance(CaseStatus.FAULTED);
    CaseInstance waiting = newInstance(CaseStatus.WAITING);

    repo.save(running, TENANT_A);
    repo.save(completed, TENANT_A);
    repo.save(faulted, TENANT_A);
    repo.save(waiting, TENANT_A);

    List<CaseInstance> nonTerminal = repo.findNonTerminal(100);
    assertThat(nonTerminal).hasSize(2);
    assertThat(nonTerminal)
        .extracting(CaseInstance::getState)
        .containsExactlyInAnyOrder(CaseStatus.RUNNING, CaseStatus.WAITING);
  }

  @Test
  void crossTenant_findByUuid_findsAcrossTenants() {
    CaseInstance ci = newInstance(CaseStatus.RUNNING);
    repo.save(ci, TENANT_A);

    CrossTenantCaseInstanceRepository crossTenant = repo;
    assertThat(crossTenant.findByUuid(ci.getUuid())).isPresent();
    assertThat(crossTenant.findByUuid(ci.getUuid()).get().getUuid()).isEqualTo(ci.getUuid());
  }

  @Test
  void crossTenant_findNonTerminal_returnsBothTenants() {
    CaseInstance a = newInstance(CaseStatus.RUNNING);
    CaseInstance b = newInstance(CaseStatus.RUNNING);
    repo.save(a, TENANT_A);
    repo.save(b, TENANT_B);

    List<CaseInstance> results = repo.findNonTerminal(100);
    assertThat(results).hasSize(2);
  }

  @Test
  void tenantIsolation_findAll() {
    repo.save(newInstance(CaseStatus.RUNNING), TENANT_A);
    repo.save(newInstance(CaseStatus.RUNNING), TENANT_A);
    repo.save(newInstance(CaseStatus.RUNNING), TENANT_B);

    assertThat(repo.findAll(TENANT_A)).hasSize(2);
    assertThat(repo.findAll(TENANT_B)).hasSize(1);
  }

  @Test
  void tenantIsolation_findByUuid_wrongTenant() {
    CaseInstance ci = newInstance(CaseStatus.RUNNING);
    repo.save(ci, TENANT_A);

    assertThat(repo.findByUuid(ci.getUuid(), TENANT_B)).isEmpty();
    assertThat(repo.findByUuid(ci.getUuid(), TENANT_A)).isPresent();
  }

  @Test
  void restart_simulation_idContinues() {
    repo.save(newInstance(CaseStatus.RUNNING), TENANT_A);
    repo.save(newInstance(CaseStatus.RUNNING), TENANT_A);
    repo.save(newInstance(CaseStatus.RUNNING), TENANT_A);

    DataStoreEventLogRepository eventLogRepo2 = new DataStoreEventLogRepository(store);
    DataStoreCaseInstanceRepository repo2 =
        new DataStoreCaseInstanceRepository(store, eventLogRepo2, null);

    CaseInstance postRestart = newInstance(CaseStatus.RUNNING);
    repo2.save(postRestart, TENANT_A);

    assertThat(postRestart.id).isGreaterThan(3);
  }

  @Test
  void updateStateAndAppendEvent_refreshesSnapshot() {
    AtomicBoolean called = new AtomicBoolean(false);
    CaseContextRecoveryStrategy stubStrategy =
        new CaseContextRecoveryStrategy() {
          @Override
          public CaseContext recover(CaseInstance instance) {
            return null;
          }

          @Override
          public void onContextChanged(CaseInstance instance, CaseContext context) {
            called.set(true);
          }
        };

    DataStoreCaseInstanceRepository repoWithStrategy =
        new DataStoreCaseInstanceRepository(store, eventLogRepo, stubStrategy);

    CaseInstance ci = newInstance(CaseStatus.RUNNING);
    ci.setCaseContext(mock(CaseContext.class));
    repoWithStrategy.save(ci, TENANT_A);

    called.set(false);
    EventLog event = newEventLog(ci.getUuid());
    ci.setState(CaseStatus.COMPLETED);
    repoWithStrategy.updateStateAndAppendEvent(ci, event, TENANT_A);

    assertThat(called.get()).isTrue();
  }
}
