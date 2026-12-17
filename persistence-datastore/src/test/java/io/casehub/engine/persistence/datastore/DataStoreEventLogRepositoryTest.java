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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.api.model.event.EventStreamType;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.spi.query.EventLogQuery;
import io.casehub.platform.api.data.memory.InMemoryDataStore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DataStoreEventLogRepositoryTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String TENANT_A = "tenant-a";
  private static final String TENANT_B = "tenant-b";

  private InMemoryDataStore store;
  private DataStoreEventLogRepository repo;

  @BeforeEach
  void init() {
    store = new InMemoryDataStore();
    store.clear();
    repo = new DataStoreEventLogRepository(store);
  }

  private EventLog newEvent(UUID caseId, CaseHubEventType type, String workerId) {
    EventLog e = new EventLog();
    e.setCaseId(caseId);
    e.setEventType(type);
    e.setWorkerId(workerId);
    e.setTimestamp(Instant.now());
    e.setStreamType(EventStreamType.CASE);
    return e;
  }

  private EventLog newEventWithPayload(UUID caseId, CaseHubEventType type, String workerId) {
    EventLog e = newEvent(caseId, type, workerId);
    ObjectNode payload = MAPPER.createObjectNode();
    payload.put("key", "value");
    e.setPayload(payload);
    ObjectNode metadata = MAPPER.createObjectNode();
    metadata.put("correlationKey", workerId + "-correlation");
    e.setMetadata(metadata);
    return e;
  }

  @Test
  void append_and_findById_roundTrip() {
    UUID caseId = UUID.randomUUID();
    EventLog event = newEventWithPayload(caseId, CaseHubEventType.CASE_STARTED, "worker-1");

    repo.append(event, TENANT_A);

    assertThat(event.id).isPositive();
    assertThat(event.getSeq()).isPositive();

    EventLog found = repo.findById(event.id, TENANT_A);
    assertThat(found).isNotNull();
    assertThat(found.getCaseId()).isEqualTo(caseId);
    assertThat(found.getEventType()).isEqualTo(CaseHubEventType.CASE_STARTED);
    assertThat(found.getWorkerId()).isEqualTo("worker-1");
    assertThat(found.getStreamType()).isEqualTo(EventStreamType.CASE);
    assertThat(found.getPayload().get("key").asText()).isEqualTo("value");
    assertThat(found.getMetadata().get("correlationKey").asText())
        .isEqualTo("worker-1-correlation");
  }

  @Test
  void appendAndReturnId_returnsAssignedId() {
    EventLog event = newEvent(UUID.randomUUID(), CaseHubEventType.CASE_STARTED, null);
    Long id = repo.appendAndReturnId(event, TENANT_A);
    assertThat(id).isEqualTo(event.id);
    assertThat(id).isPositive();
  }

  @Test
  void findById_wrongTenant_returnsNull() {
    EventLog event = newEvent(UUID.randomUUID(), CaseHubEventType.CASE_STARTED, null);
    repo.append(event, TENANT_A);
    assertThat(repo.findById(event.id, TENANT_B)).isNull();
  }

  @Test
  void findByCaseAndTypes_filtersCorrectly() {
    UUID caseId = UUID.randomUUID();
    repo.append(newEvent(caseId, CaseHubEventType.CASE_STARTED, null), TENANT_A);
    repo.append(newEvent(caseId, CaseHubEventType.CASE_COMPLETED, null), TENANT_A);
    repo.append(newEvent(caseId, CaseHubEventType.WORKER_SCHEDULED, "w1"), TENANT_A);

    List<EventLog> results =
        repo.findByCaseAndTypes(
            caseId,
            List.of(CaseHubEventType.CASE_STARTED, CaseHubEventType.CASE_COMPLETED),
            TENANT_A);
    assertThat(results).hasSize(2);
    assertThat(results)
        .extracting(EventLog::getEventType)
        .containsExactlyInAnyOrder(CaseHubEventType.CASE_STARTED, CaseHubEventType.CASE_COMPLETED);
  }

  @Test
  void findSchedulingEvents_withAfterFilter() {
    UUID caseId = UUID.randomUUID();
    Instant t1 = Instant.parse("2026-01-01T00:00:00Z");
    Instant t2 = Instant.parse("2026-01-02T00:00:00Z");
    Instant t3 = Instant.parse("2026-01-03T00:00:00Z");

    EventLog e1 = newEvent(caseId, CaseHubEventType.WORKER_SCHEDULED, "w1");
    e1.setTimestamp(t1);
    EventLog e2 = newEvent(caseId, CaseHubEventType.WORKER_EXECUTION_STARTED, "w1");
    e2.setTimestamp(t2);
    EventLog e3 = newEvent(caseId, CaseHubEventType.WORKER_EXECUTION_COMPLETED, "w1");
    e3.setTimestamp(t3);

    repo.append(e1, TENANT_A);
    repo.append(e2, TENANT_A);
    repo.append(e3, TENANT_A);

    List<EventLog> after =
        repo.findSchedulingEvents(caseId, "w1", Instant.parse("2026-01-01T12:00:00Z"), TENANT_A);
    assertThat(after).hasSize(2);
  }

  @Test
  void findSchedulingEvents_withoutAfterFilter() {
    UUID caseId = UUID.randomUUID();
    EventLog e1 = newEvent(caseId, CaseHubEventType.WORKER_SCHEDULED, "w1");
    EventLog e2 = newEvent(caseId, CaseHubEventType.WORKER_EXECUTION_STARTED, "w1");
    repo.append(e1, TENANT_A);
    repo.append(e2, TENANT_A);

    List<EventLog> all = repo.findSchedulingEvents(caseId, "w1", null, TENANT_A);
    assertThat(all).hasSize(2);
  }

  @Test
  void findByWorkerAndType_filtersCorrectly() {
    UUID caseId = UUID.randomUUID();
    repo.append(newEvent(caseId, CaseHubEventType.WORKER_SCHEDULED, "w1"), TENANT_A);
    repo.append(newEvent(caseId, CaseHubEventType.WORKER_SCHEDULED, "w2"), TENANT_A);

    List<EventLog> results =
        repo.findByWorkerAndType("w1", CaseHubEventType.WORKER_SCHEDULED, TENANT_A);
    assertThat(results).hasSize(1);
    assertThat(results.get(0).getWorkerId()).isEqualTo("w1");
  }

  @Test
  void findByCaseAndWorkerAndType_filtersCorrectly() {
    UUID c1 = UUID.randomUUID();
    UUID c2 = UUID.randomUUID();
    repo.append(newEvent(c1, CaseHubEventType.WORKER_SCHEDULED, "w1"), TENANT_A);
    repo.append(newEvent(c2, CaseHubEventType.WORKER_SCHEDULED, "w1"), TENANT_A);

    List<EventLog> results =
        repo.findByCaseAndWorkerAndType(c1, "w1", CaseHubEventType.WORKER_SCHEDULED, TENANT_A);
    assertThat(results).hasSize(1);
    assertThat(results.get(0).getCaseId()).isEqualTo(c1);
  }

  @Test
  void deleteByCaseAndWorkerAndType_removesMatching() {
    UUID caseId = UUID.randomUUID();
    repo.append(newEvent(caseId, CaseHubEventType.WORKER_SCHEDULED, "w1"), TENANT_A);
    repo.append(newEvent(caseId, CaseHubEventType.WORKER_SCHEDULED, "w2"), TENANT_A);

    repo.deleteByCaseAndWorkerAndType(caseId, "w1", CaseHubEventType.WORKER_SCHEDULED, TENANT_A);

    assertThat(
            repo.findByCaseAndWorkerAndType(
                caseId, "w1", CaseHubEventType.WORKER_SCHEDULED, TENANT_A))
        .isEmpty();
    assertThat(
            repo.findByCaseAndWorkerAndType(
                caseId, "w2", CaseHubEventType.WORKER_SCHEDULED, TENANT_A))
        .hasSize(1);
  }

  @Test
  void findByCaseWithFilters_eventTypeAndStreamType() {
    UUID caseId = UUID.randomUUID();
    EventLog e1 = newEvent(caseId, CaseHubEventType.CASE_STARTED, null);
    e1.setStreamType(EventStreamType.CASE);
    EventLog e2 = newEvent(caseId, CaseHubEventType.WORKER_SCHEDULED, "w1");
    e2.setStreamType(EventStreamType.WORKER);
    repo.append(e1, TENANT_A);
    repo.append(e2, TENANT_A);

    List<EventLog> results =
        repo.findByCaseWithFilters(
            caseId,
            List.of(CaseHubEventType.CASE_STARTED, CaseHubEventType.WORKER_SCHEDULED),
            List.of(EventStreamType.CASE),
            TENANT_A);
    assertThat(results).hasSize(1);
    assertThat(results.get(0).getEventType()).isEqualTo(CaseHubEventType.CASE_STARTED);
  }

  @Test
  void query_pagination() {
    UUID caseId = UUID.randomUUID();
    for (int i = 0; i < 10; i++) {
      repo.append(newEvent(caseId, CaseHubEventType.CASE_STARTED, null), TENANT_A);
    }

    EventLogQuery q = EventLogQuery.builder(caseId).page(0).size(3).build();
    List<EventLog> page0 = repo.query(q, TENANT_A);
    assertThat(page0).hasSize(3);
  }

  @Test
  void count_returnsCorrectTotal() {
    UUID caseId = UUID.randomUUID();
    repo.append(newEvent(caseId, CaseHubEventType.CASE_STARTED, null), TENANT_A);
    repo.append(newEvent(caseId, CaseHubEventType.CASE_COMPLETED, null), TENANT_A);
    repo.append(newEvent(UUID.randomUUID(), CaseHubEventType.CASE_STARTED, null), TENANT_A);

    EventLogQuery q = EventLogQuery.builder(caseId).build();
    assertThat(repo.count(q, TENANT_A)).isEqualTo(2);
  }

  @Test
  void crossTenant_findByTypes_returnsBothTenants() {
    UUID c1 = UUID.randomUUID();
    UUID c2 = UUID.randomUUID();
    repo.append(newEvent(c1, CaseHubEventType.CASE_STARTED, null), TENANT_A);
    repo.append(newEvent(c2, CaseHubEventType.CASE_STARTED, null), TENANT_B);

    List<EventLog> results = repo.findByTypes(List.of(CaseHubEventType.CASE_STARTED));
    assertThat(results).hasSize(2);
  }

  @Test
  void crossTenant_findById_noTenantFilter() {
    EventLog event = newEvent(UUID.randomUUID(), CaseHubEventType.CASE_STARTED, null);
    repo.append(event, TENANT_A);

    assertThat(repo.findById(event.id)).isPresent();
    assertThat(repo.findById(event.id).get().getCaseId()).isEqualTo(event.getCaseId());
  }

  @Test
  void crossTenant_findSubmittedWorkWithoutCompletion() {
    UUID caseId = UUID.randomUUID();
    EventLog submitted = newEvent(caseId, CaseHubEventType.WORK_SUBMITTED, "w1");
    ObjectNode meta1 = MAPPER.createObjectNode();
    meta1.put("correlationKey", "corr-1");
    submitted.setMetadata(meta1);
    repo.append(submitted, TENANT_A);

    EventLog submitted2 = newEvent(caseId, CaseHubEventType.WORK_SUBMITTED, "w2");
    ObjectNode meta2 = MAPPER.createObjectNode();
    meta2.put("correlationKey", "corr-2");
    submitted2.setMetadata(meta2);
    repo.append(submitted2, TENANT_A);

    EventLog completed = newEvent(caseId, CaseHubEventType.WORK_COMPLETED, "w1");
    ObjectNode meta3 = MAPPER.createObjectNode();
    meta3.put("correlationKey", "corr-1");
    completed.setMetadata(meta3);
    repo.append(completed, TENANT_A);

    List<String> incomplete = repo.findSubmittedWorkWithoutCompletion();
    assertThat(incomplete).containsExactly("corr-2");
  }

  @Test
  void restart_simulation_countersContinue() {
    repo.append(newEvent(UUID.randomUUID(), CaseHubEventType.CASE_STARTED, null), TENANT_A);
    repo.append(newEvent(UUID.randomUUID(), CaseHubEventType.CASE_STARTED, null), TENANT_A);
    repo.append(newEvent(UUID.randomUUID(), CaseHubEventType.CASE_STARTED, null), TENANT_A);

    DataStoreEventLogRepository repo2 = new DataStoreEventLogRepository(store);

    EventLog postRestart = newEvent(UUID.randomUUID(), CaseHubEventType.CASE_STARTED, null);
    repo2.append(postRestart, TENANT_A);

    assertThat(postRestart.id).isGreaterThan(3);
    assertThat(postRestart.getSeq()).isGreaterThan(3);

    assertThat(repo2.findById(1L, TENANT_A)).isNotNull();
    assertThat(repo2.findById(2L, TENANT_A)).isNotNull();
    assertThat(repo2.findById(3L, TENANT_A)).isNotNull();
    assertThat(repo2.findById(postRestart.id, TENANT_A)).isNotNull();
  }
}
