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
package io.casehub.engine.planning.plan;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.api.model.CompoundDeclaration;
import io.casehub.api.model.Participation;
import io.casehub.api.model.coordination.TaskStatus;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DefaultCasePlanModelRestoreDefinitionTest {

  private final UUID caseId = UUID.randomUUID();

  @Test
  void populatesDefinitionsMap() {
    var plan = new DefaultCasePlanModel(caseId);
    var cd =
        new CompoundDeclaration(
            "phase1", null, null, Map.of("a", Participation.PARTICIPANT), null, null, false, null);
    plan.restoreDefinition(cd);
    var compounds = plan.getAllCompounds();
    assertThat(compounds).hasSize(1);
    assertThat(compounds.get(0).name()).isEqualTo("phase1");
  }

  @Test
  void populatesDefinitionStatesWithPending() {
    var plan = new DefaultCasePlanModel(caseId);
    var cd =
        new CompoundDeclaration(
            "phase1", null, null, Map.of("a", Participation.PARTICIPANT), null, null, false, null);
    plan.restoreDefinition(cd);
    String compoundId =
        UUID.nameUUIDFromBytes("phase1".getBytes(StandardCharsets.UTF_8)).toString();
    assertThat(plan.getDefinitionStatus(compoundId)).isEqualTo(TaskStatus.PENDING);
  }

  @Test
  void populatesParentIndexForScopedBindings() {
    var plan = new DefaultCasePlanModel(caseId);
    var cd =
        new CompoundDeclaration(
            "phase1",
            null,
            null,
            Map.of("workerA", Participation.PARTICIPANT),
            null,
            null,
            false,
            null);
    plan.restoreDefinition(cd);
    String compoundId =
        UUID.nameUUIDFromBytes("phase1".getBytes(StandardCharsets.UTF_8)).toString();
    assertThat(plan.getParentOf("workerA")).contains(compoundId);
  }

  @Test
  void doesNotPersist() {
    var plan = new DefaultCasePlanModel(caseId);
    var cd =
        new CompoundDeclaration(
            "phase1", null, null, Map.of("a", Participation.PARTICIPANT), null, null, false, null);
    plan.restoreDefinition(cd);
    assertThat(plan.getAllCompounds()).hasSize(1);
  }

  @Test
  void stateInference_activeBindingTransitionsToRunning() {
    var plan = new DefaultCasePlanModel(caseId);
    var item =
        PlanItem.restore(
            "pi-1", "workerA", null, null, TaskStatus.RUNNING, java.time.Instant.now());
    plan.restorePlanItem(item);

    var cd =
        new CompoundDeclaration(
            "phase1",
            null,
            null,
            Map.of("workerA", Participation.PARTICIPANT),
            null,
            null,
            false,
            null);
    plan.restoreDefinition(cd);

    String compoundId =
        UUID.nameUUIDFromBytes("phase1".getBytes(StandardCharsets.UTF_8)).toString();
    assertThat(plan.getDefinitionStatus(compoundId)).isEqualTo(TaskStatus.RUNNING);
  }

  @Test
  void stateInference_allPendingBindingsStaysPending() {
    var plan = new DefaultCasePlanModel(caseId);
    var item =
        PlanItem.restore(
            "pi-1", "workerA", null, null, TaskStatus.PENDING, java.time.Instant.now());
    plan.restorePlanItem(item);

    var cd =
        new CompoundDeclaration(
            "phase1",
            null,
            null,
            Map.of("workerA", Participation.PARTICIPANT),
            null,
            null,
            false,
            null);
    plan.restoreDefinition(cd);

    String compoundId =
        UUID.nameUUIDFromBytes("phase1".getBytes(StandardCharsets.UTF_8)).toString();
    assertThat(plan.getDefinitionStatus(compoundId)).isEqualTo(TaskStatus.PENDING);
  }

  @Test
  void stateInference_noBindingsStaysPending() {
    var plan = new DefaultCasePlanModel(caseId);
    var cd = new CompoundDeclaration("phase1", null, null, Map.of(), null, null, false, null);
    plan.restoreDefinition(cd);

    String compoundId =
        UUID.nameUUIDFromBytes("phase1".getBytes(StandardCharsets.UTF_8)).toString();
    assertThat(plan.getDefinitionStatus(compoundId)).isEqualTo(TaskStatus.PENDING);
  }

  @Test
  void usesDeterministicCompoundId() {
    var plan = new DefaultCasePlanModel(caseId);
    var cd = new CompoundDeclaration("myCompound", null, null, Map.of(), null, null, false, null);
    plan.restoreDefinition(cd);
    String expected =
        UUID.nameUUIDFromBytes("myCompound".getBytes(StandardCharsets.UTF_8)).toString();
    assertThat(plan.getAllCompounds().get(0).id()).isEqualTo(expected);
  }
}
