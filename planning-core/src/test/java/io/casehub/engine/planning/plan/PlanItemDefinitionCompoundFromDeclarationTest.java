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
import static org.mockito.Mockito.mock;

import io.casehub.api.model.CompoundDeclaration;
import io.casehub.api.model.Participation;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlanItemDefinitionCompoundFromDeclarationTest {

  @Test
  void producesCompoundWithAllFields() {
    var cd =
        new CompoundDeclaration(
            "extraction",
            "3",
            "ORCHESTRATED",
            Map.of("a", Participation.PARTICIPANT, "b", Participation.COMPANION),
            null,
            null,
            true,
            "parallel");
    var compound = PlanItemDefinition.Compound.fromDeclaration(cd);
    assertThat(compound.name()).isEqualTo("extraction");
    assertThat(compound.planningStrategy()).isEqualTo("parallel");
    assertThat(compound.repeatable()).isTrue();
    assertThat(compound.dispatchMode()).isEqualTo(DispatchMode.ORCHESTRATED);
    assertThat(compound.completion()).isInstanceOf(CompletionSemantics.MOfN.class);
    assertThat(((CompletionSemantics.MOfN) compound.completion()).m()).isEqualTo(3);
    assertThat(compound.scopedBindings()).containsEntry("a", Participation.PARTICIPANT);
    assertThat(compound.scopedBindings()).containsEntry("b", Participation.COMPANION);
  }

  @Test
  void generatesDeterministicUuid() {
    var cd1 = new CompoundDeclaration("phase1", null, null, Map.of(), null, null, false, null);
    var cd2 = new CompoundDeclaration("phase1", null, null, Map.of(), null, null, false, null);
    assertThat(PlanItemDefinition.Compound.fromDeclaration(cd1).id())
        .isEqualTo(PlanItemDefinition.Compound.fromDeclaration(cd2).id());
  }

  @Test
  void differentNamesProduceDifferentUuids() {
    var cd1 = new CompoundDeclaration("alpha", null, null, Map.of(), null, null, false, null);
    var cd2 = new CompoundDeclaration("beta", null, null, Map.of(), null, null, false, null);
    assertThat(PlanItemDefinition.Compound.fromDeclaration(cd1).id())
        .isNotEqualTo(PlanItemDefinition.Compound.fromDeclaration(cd2).id());
  }

  @Test
  void deterministicIdMatchesNameUuidFromBytes() {
    var cd = new CompoundDeclaration("phase1", null, null, Map.of(), null, null, false, null);
    String expected = UUID.nameUUIDFromBytes("phase1".getBytes(StandardCharsets.UTF_8)).toString();
    assertThat(PlanItemDefinition.Compound.fromDeclaration(cd).id()).isEqualTo(expected);
  }

  @Test
  void parsesAllSemantics() {
    var cd = new CompoundDeclaration("c", "all", null, Map.of(), null, null, false, null);
    assertThat(PlanItemDefinition.Compound.fromDeclaration(cd).completion())
        .isInstanceOf(CompletionSemantics.All.class);
  }

  @Test
  void parsesFirstWinsSemantics() {
    var cd = new CompoundDeclaration("c", "firstWins", null, Map.of(), null, null, false, null);
    assertThat(PlanItemDefinition.Compound.fromDeclaration(cd).completion())
        .isInstanceOf(CompletionSemantics.FirstWins.class);
  }

  @Test
  void parsesMofNSemantics() {
    var cd = new CompoundDeclaration("c", "5", null, Map.of(), null, null, false, null);
    var cs = PlanItemDefinition.Compound.fromDeclaration(cd).completion();
    assertThat(cs).isInstanceOf(CompletionSemantics.MOfN.class);
    assertThat(((CompletionSemantics.MOfN) cs).m()).isEqualTo(5);
  }

  @Test
  void parsesNullSemanticsAsAll() {
    var cd = new CompoundDeclaration("c", null, null, Map.of(), null, null, false, null);
    assertThat(PlanItemDefinition.Compound.fromDeclaration(cd).completion())
        .isInstanceOf(CompletionSemantics.All.class);
  }

  @Test
  void parsesOrchestratedDispatchMode() {
    var cd = new CompoundDeclaration("c", null, "ORCHESTRATED", Map.of(), null, null, false, null);
    assertThat(PlanItemDefinition.Compound.fromDeclaration(cd).dispatchMode())
        .isEqualTo(DispatchMode.ORCHESTRATED);
  }

  @Test
  void parsesNullDispatchModeAsChoreographed() {
    var cd = new CompoundDeclaration("c", null, null, Map.of(), null, null, false, null);
    assertThat(PlanItemDefinition.Compound.fromDeclaration(cd).dispatchMode())
        .isEqualTo(DispatchMode.CHOREOGRAPHED);
  }

  @Test
  void preservesEntryAndExitConditions() {
    io.casehub.platform.api.expression.ExpressionEvaluator entry =
        mock(io.casehub.platform.api.expression.ExpressionEvaluator.class);
    io.casehub.platform.api.expression.ExpressionEvaluator exit =
        mock(io.casehub.platform.api.expression.ExpressionEvaluator.class);
    var cd = new CompoundDeclaration("c", null, null, Map.of(), entry, exit, false, null);
    var compound = PlanItemDefinition.Compound.fromDeclaration(cd);
    assertThat(compound.entryCondition()).isSameAs(entry);
    assertThat(compound.exitCondition()).isSameAs(exit);
  }

  @Test
  void emptyBindingsProducesEmptyMap() {
    var cd = new CompoundDeclaration("c", null, null, Map.of(), null, null, false, null);
    assertThat(PlanItemDefinition.Compound.fromDeclaration(cd).scopedBindings()).isEmpty();
  }
}
