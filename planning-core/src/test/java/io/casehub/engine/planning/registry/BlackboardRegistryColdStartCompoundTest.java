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
package io.casehub.engine.planning.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.casehub.api.model.CaseDefinition;
import io.casehub.api.model.CompoundDeclaration;
import io.casehub.api.model.Participation;
import io.casehub.api.model.coordination.TaskStatus;
import io.casehub.engine.common.internal.model.CompoundDefinitionRecord;
import io.casehub.engine.common.internal.model.PlanModelStateRecord;
import io.casehub.engine.common.spi.PlanModelStore;
import io.casehub.engine.planning.plan.CasePlanModel;
import io.casehub.platform.api.identity.TenancyConstants;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BlackboardRegistryColdStartCompoundTest {

  @Test
  void coldStart_configuredTrue_nonAdaptedCompoundsRestored() {
    UUID caseId = UUID.randomUUID();
    String tenancyId = TenancyConstants.DEFAULT_TENANT_ID;

    var stateRecord = new PlanModelStateRecord(caseId, null, null, null, null, true, tenancyId);

    var store = mock(PlanModelStore.class);
    when(store.findByCaseId(caseId, tenancyId)).thenReturn(List.of());
    when(store.findCompoundsByCaseId(caseId, tenancyId)).thenReturn(List.of());
    when(store.findPlanModelState(caseId, tenancyId)).thenReturn(Optional.of(stateRecord));

    var registry = new BlackboardRegistry(store);

    var compound =
        new CompoundDeclaration(
            "extraction",
            "3",
            null,
            Map.of("workerA", Participation.PARTICIPANT),
            null,
            null,
            false,
            null);
    var definition =
        CaseDefinition.builder()
            .namespace("test")
            .name("test")
            .version("1.0.0")
            .compound(compound)
            .build();

    CasePlanModel plan = registry.getOrCreate(caseId, tenancyId, definition);

    assertThat(plan.getAllCompounds()).hasSize(1);
    assertThat(plan.getAllCompounds().get(0).name()).isEqualTo("extraction");
    assertThat(plan.getAllCompounds().get(0).scopedBindings())
        .containsEntry("workerA", Participation.PARTICIPANT);
  }

  @Test
  void coldStart_configuredFalse_noRestoreDefinitionCalled() {
    UUID caseId = UUID.randomUUID();
    String tenancyId = TenancyConstants.DEFAULT_TENANT_ID;

    var store = mock(PlanModelStore.class);
    when(store.findByCaseId(caseId, tenancyId)).thenReturn(List.of());
    when(store.findCompoundsByCaseId(caseId, tenancyId)).thenReturn(List.of());
    when(store.findPlanModelState(caseId, tenancyId)).thenReturn(Optional.empty());

    var registry = new BlackboardRegistry(store);

    var compound =
        new CompoundDeclaration("extraction", null, null, Map.of(), null, null, false, null);
    var definition =
        CaseDefinition.builder()
            .namespace("test")
            .name("test")
            .version("1.0.0")
            .compound(compound)
            .build();

    CasePlanModel plan = registry.getOrCreate(caseId, tenancyId, definition);

    assertThat(plan.getAllCompounds()).isEmpty();
  }

  @Test
  void coldStart_adaptedCompoundSkipped() {
    UUID caseId = UUID.randomUUID();
    String tenancyId = TenancyConstants.DEFAULT_TENANT_ID;

    String deterministicId =
        UUID.nameUUIDFromBytes("extraction".getBytes(StandardCharsets.UTF_8)).toString();

    var adaptedRecord =
        new CompoundDefinitionRecord(
            deterministicId,
            caseId,
            "extraction",
            TaskStatus.RUNNING,
            1,
            null,
            "ALL",
            "CHOREOGRAPHED",
            null,
            false,
            null,
            null,
            tenancyId);

    var stateRecord = new PlanModelStateRecord(caseId, null, null, null, null, true, tenancyId);

    var store = mock(PlanModelStore.class);
    when(store.findByCaseId(caseId, tenancyId)).thenReturn(List.of());
    when(store.findCompoundsByCaseId(caseId, tenancyId)).thenReturn(List.of(adaptedRecord));
    when(store.findPlanModelState(caseId, tenancyId)).thenReturn(Optional.of(stateRecord));

    var registry = new BlackboardRegistry(store);

    var compound =
        new CompoundDeclaration(
            "extraction",
            null,
            null,
            Map.of("workerA", Participation.PARTICIPANT),
            null,
            null,
            false,
            null);
    var definition =
        CaseDefinition.builder()
            .namespace("test")
            .name("test")
            .version("1.0.0")
            .compound(compound)
            .build();

    CasePlanModel plan = registry.getOrCreate(caseId, tenancyId, definition);

    // Only the adapted compound from the store — restoreDefinition NOT called
    assertThat(plan.getAllCompounds()).hasSize(1);
    assertThat(plan.getDefinitionStatus(deterministicId)).isEqualTo(TaskStatus.RUNNING);
  }

  @Test
  void coldStart_mixOfAdaptedAndNonAdapted() {
    UUID caseId = UUID.randomUUID();
    String tenancyId = TenancyConstants.DEFAULT_TENANT_ID;

    String adaptedId = UUID.nameUUIDFromBytes("phase1".getBytes(StandardCharsets.UTF_8)).toString();

    var adaptedRecord =
        new CompoundDefinitionRecord(
            adaptedId,
            caseId,
            "phase1",
            TaskStatus.COMPLETED,
            2,
            null,
            "ALL",
            "CHOREOGRAPHED",
            null,
            false,
            null,
            null,
            tenancyId);

    var stateRecord = new PlanModelStateRecord(caseId, null, null, null, null, true, tenancyId);

    var store = mock(PlanModelStore.class);
    when(store.findByCaseId(caseId, tenancyId)).thenReturn(List.of());
    when(store.findCompoundsByCaseId(caseId, tenancyId)).thenReturn(List.of(adaptedRecord));
    when(store.findPlanModelState(caseId, tenancyId)).thenReturn(Optional.of(stateRecord));

    var registry = new BlackboardRegistry(store);

    var cd1 = new CompoundDeclaration("phase1", null, null, Map.of(), null, null, false, null);
    var cd2 =
        new CompoundDeclaration(
            "phase2",
            null,
            null,
            Map.of("workerB", Participation.PARTICIPANT),
            null,
            null,
            false,
            null);
    var definition =
        CaseDefinition.builder()
            .namespace("test")
            .name("test")
            .version("1.0.0")
            .compound(cd1)
            .compound(cd2)
            .build();

    CasePlanModel plan = registry.getOrCreate(caseId, tenancyId, definition);

    // phase1 from store (adapted), phase2 from definition (non-adapted)
    assertThat(plan.getAllCompounds()).hasSize(2);
  }

  @Test
  void coldStart_noCompoundsInDefinition_noop() {
    UUID caseId = UUID.randomUUID();
    String tenancyId = TenancyConstants.DEFAULT_TENANT_ID;

    var stateRecord = new PlanModelStateRecord(caseId, null, null, null, null, true, tenancyId);

    var store = mock(PlanModelStore.class);
    when(store.findByCaseId(caseId, tenancyId)).thenReturn(List.of());
    when(store.findCompoundsByCaseId(caseId, tenancyId)).thenReturn(List.of());
    when(store.findPlanModelState(caseId, tenancyId)).thenReturn(Optional.of(stateRecord));

    var registry = new BlackboardRegistry(store);

    var definition =
        CaseDefinition.builder().namespace("test").name("test").version("1.0.0").build();

    CasePlanModel plan = registry.getOrCreate(caseId, tenancyId, definition);
    assertThat(plan.getAllCompounds()).isEmpty();
  }
}
