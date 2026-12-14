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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.casehub.api.context.PropagationContext;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.api.model.event.EventStreamType;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.CaseMetaModelRepository;
import io.casehub.engine.common.spi.EngineLifecycleSimulator;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import io.casehub.engine.common.spi.loader.CaseInstanceLoader;
import io.casehub.engine.runtime.context.CaseContextImpl;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(JpaRestartTestProfile.class)
class CaseRehydrationRestartTest {

  private static final String TENANT = "test-tenant";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Inject EngineLifecycleSimulator simulator;
  @Inject CaseInstanceRepository repository;
  @Inject CaseMetaModelRepository metaModelRepository;
  @Inject EventLogRepository eventLogRepository;
  @Inject CaseInstanceCache cache;
  @Inject CaseInstanceLoader loader;

  @Test
  void rehydration_restores_context_snapshot_after_restart() {
    CaseContextImpl context = new CaseContextImpl(Map.of("patientId", "P-100", "status", "triage"));
    CaseInstance instance = createAndPersistCase(CaseStatus.RUNNING);
    instance.setContextSnapshot(context.asJsonNode());
    repository.update(instance, TENANT);

    simulator.simulateRestart();

    CaseInstance reloaded = loader.require(instance.getUuid(), TENANT);
    assertThat(reloaded.getCaseContext()).isNotNull();
    assertThat(reloaded.getCaseContext().get("patientId")).isEqualTo("P-100");
    assertThat(reloaded.getCaseContext().get("status")).isEqualTo("triage");
  }

  @Test
  void rehydration_restores_propagation_context_after_restart() {
    CaseInstance instance = createAndPersistCase(CaseStatus.RUNNING);
    Instant deadline = Instant.now().plusSeconds(300);
    String propCtxJson =
        String.format(
            "{\"traceId\":\"trace-rehydrate-1\","
                + "\"inheritedAttributes\":{\"userId\":\"u42\"},"
                + "\"deadline\":\"%s\","
                + "\"remainingBudget\":\"PT5M\"}",
            deadline.toString());
    instance.setRawPropagationContextJson(propCtxJson);
    instance.setContextSnapshot(new CaseContextImpl().asJsonNode());
    repository.update(instance, TENANT);

    simulator.simulateRestart();

    CaseInstance reloaded = loader.require(instance.getUuid(), TENANT);
    PropagationContext prop = reloaded.getPropagationContext();
    assertThat(prop).isNotNull();
    assertThat(prop.getTraceId()).isEqualTo("trace-rehydrate-1");
    assertThat(prop.getAttribute("userId")).hasValue("u42");
    assertThat(prop.getDeadline()).isPresent();
  }

  @Test
  void rehydration_child_budget_derives_from_deadline_not_remaining_budget() {
    CaseInstance instance = createAndPersistCase(CaseStatus.RUNNING);
    Instant deadline = Instant.now().plusSeconds(60);
    String propCtxJson =
        String.format(
            "{\"traceId\":\"trace-budget\","
                + "\"inheritedAttributes\":{},"
                + "\"deadline\":\"%s\","
                + "\"remainingBudget\":\"PT10M\"}",
            deadline.toString());
    instance.setRawPropagationContextJson(propCtxJson);
    instance.setContextSnapshot(new CaseContextImpl().asJsonNode());
    repository.update(instance, TENANT);

    simulator.simulateRestart();

    CaseInstance reloaded = loader.require(instance.getUuid(), TENANT);
    PropagationContext prop = reloaded.getPropagationContext();
    assertThat(prop).isNotNull();

    PropagationContext child = prop.createChild();
    Duration childBudget = child.getRemainingBudget().orElseThrow();
    assertThat(childBudget.toSeconds())
        .as("Child budget should derive from deadline (~60s), not remainingBudget (10m)")
        .isLessThanOrEqualTo(65)
        .isGreaterThanOrEqualTo(50);
  }

  @Test
  void rehydration_restores_reached_goal_names_after_restart() {
    CaseInstance instance = createAndPersistCase(CaseStatus.RUNNING);
    instance.setContextSnapshot(new CaseContextImpl().asJsonNode());
    repository.update(instance, TENANT);

    appendGoalReachedEvent(instance.getUuid(), "revenue-target");
    appendGoalReachedEvent(instance.getUuid(), "compliance-check");

    simulator.simulateRestart();

    CaseInstance reloaded = loader.require(instance.getUuid(), TENANT);
    assertThat(reloaded.getReachedGoalNames())
        .containsExactlyInAnyOrder("revenue-target", "compliance-check");
  }

  @Test
  void rehydration_restores_labels_and_types_after_restart() {
    CaseInstance instance = createAndPersistCase(CaseStatus.RUNNING);
    instance.setLabels(Set.of("urgent", "escalated"));
    instance.setTypes(Set.of("investigation", "compliance"));
    instance.setContextSnapshot(new CaseContextImpl().asJsonNode());
    repository.update(instance, TENANT);

    simulator.simulateRestart();

    CaseInstance reloaded = loader.require(instance.getUuid(), TENANT);
    assertThat(reloaded.getLabels()).containsExactlyInAnyOrder("urgent", "escalated");
    assertThat(reloaded.getTypes()).containsExactlyInAnyOrder("investigation", "compliance");
  }

  @Test
  void rehydration_full_round_trip_all_fields() {
    CaseContextImpl context =
        new CaseContextImpl(Map.of("key1", "val1", "_diagnostics", Map.of("workerCount", 3)));
    CaseInstance instance = createAndPersistCase(CaseStatus.RUNNING);
    Instant deadline = Instant.now().plusSeconds(120);
    String propCtxJson =
        String.format(
            "{\"traceId\":\"trace-full\","
                + "\"inheritedAttributes\":{\"orgId\":\"org-7\"},"
                + "\"deadline\":\"%s\","
                + "\"remainingBudget\":\"PT2M\"}",
            deadline.toString());
    instance.setRawPropagationContextJson(propCtxJson);
    instance.setContextSnapshot(context.asJsonNode());
    instance.setLabels(Set.of("label-a"));
    instance.setTypes(Set.of("type-b"));
    repository.update(instance, TENANT);
    appendGoalReachedEvent(instance.getUuid(), "goal-1");

    simulator.simulateRestart();

    CaseInstance reloaded = loader.require(instance.getUuid(), TENANT);

    assertThat(reloaded.getCaseContext()).isNotNull();
    assertThat(reloaded.getCaseContext().get("key1")).isEqualTo("val1");

    assertThat(reloaded.getPropagationContext()).isNotNull();
    assertThat(reloaded.getPropagationContext().getTraceId()).isEqualTo("trace-full");
    assertThat(reloaded.getPropagationContext().getAttribute("orgId")).hasValue("org-7");

    assertThat(reloaded.getReachedGoalNames()).contains("goal-1");
    assertThat(reloaded.getLabels()).contains("label-a");
    assertThat(reloaded.getTypes()).contains("type-b");
  }

  @Test
  void loader_require_works_after_restart_no_case_not_found() {
    CaseInstance instance = createAndPersistCase(CaseStatus.RUNNING);
    instance.setContextSnapshot(new CaseContextImpl().asJsonNode());
    repository.update(instance, TENANT);

    simulator.simulateRestart();

    CaseInstance reloaded = loader.require(instance.getUuid(), TENANT);
    assertThat(reloaded).isNotNull();
    assertThat(reloaded.getUuid()).isEqualTo(instance.getUuid());
  }

  private CaseInstance createAndPersistCase(CaseStatus status) {
    CaseMetaModel meta = new CaseMetaModel();
    meta.setName("rehydration-test-" + UUID.randomUUID());
    meta.setNamespace("io.casehub.test");
    meta.setVersion("1.0.0");
    CaseMetaModel savedMeta = metaModelRepository.save(meta, TENANT);

    CaseInstance instance = new CaseInstance();
    instance.setUuid(UUID.randomUUID());
    instance.setState(status);
    instance.setCaseMetaModel(savedMeta);
    return repository.save(instance, TENANT);
  }

  private void appendGoalReachedEvent(UUID caseId, String goalName) {
    ObjectNode metadata = MAPPER.createObjectNode().put("name", goalName);
    EventLog event = new EventLog();
    event.setCaseId(caseId);
    event.setEventType(CaseHubEventType.GOAL_REACHED);
    event.setStreamType(EventStreamType.CASE);
    event.setTimestamp(Instant.now());
    event.setMetadata(metadata);
    eventLogRepository.append(event, TENANT);
  }
}
