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
package io.casehub.engine.runtime.restart;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseDefinitionRegistry;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.CaseMetaModelRepository;
import io.casehub.engine.common.spi.EngineLifecycleSimulator;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(JpaRestartTestProfile.class)
class EngineRestartHarnessTest {

  @Inject EngineLifecycleSimulator simulator;
  @Inject CaseInstanceRepository repository;
  @Inject CaseMetaModelRepository metaModelRepository;
  @Inject CaseInstanceCache cache;
  @Inject CaseDefinitionRegistry definitionRegistry;

  @Test
  void simulateRestart_clears_cache_but_preserves_jpa_state() {
    CaseInstance instance = createAndPersistCase(CaseStatus.COMPLETED);
    UUID caseId = instance.getUuid();
    cache.put(instance);
    assertThat(cache.get(caseId)).isNotNull();

    simulator.simulateRestart();

    // Terminal cases are not recovered, so the cleared cache stays empty for them.
    assertThat(cache.get(caseId)).isNull();
    assertThat(repository.findByUuid(caseId, "test-tenant")).isPresent();
  }

  @Test
  void simulateRestart_reloads_non_terminal_cases_from_jpa() {
    CaseInstance instance = createAndPersistCase(CaseStatus.RUNNING);
    UUID caseId = instance.getUuid();
    cache.put(instance);

    simulator.simulateRestart();

    // CaseRecoveryParticipant reloads non-terminal cases into the cache from JPA,
    // so the entry is a fresh instance rather than the pre-restart object.
    assertThat(cache.get(caseId)).isNotNull().isNotSameAs(instance);
    assertThat(repository.findByUuid(caseId, "test-tenant")).isPresent();
  }

  @Test
  void simulateRestart_preserves_case_definitions() {
    int definitionCountBefore = definitionRegistry.allDefinitions().size();

    simulator.simulateRestart();

    assertThat(definitionRegistry.allDefinitions()).hasSize(definitionCountBefore);
  }

  private CaseInstance createAndPersistCase(CaseStatus status) {
    io.casehub.engine.common.internal.model.CaseMetaModel meta =
        new io.casehub.engine.common.internal.model.CaseMetaModel();
    meta.setName("restart-test-case-" + UUID.randomUUID());
    meta.setNamespace("io.casehub.test");
    meta.setVersion("1.0.0");
    io.casehub.engine.common.internal.model.CaseMetaModel savedMeta =
        metaModelRepository.save(meta, "test-tenant");

    CaseInstance instance = new CaseInstance();
    instance.setUuid(UUID.randomUUID());
    instance.setState(status);
    instance.setCaseMetaModel(savedMeta);
    return repository.save(instance, "test-tenant");
  }
}
