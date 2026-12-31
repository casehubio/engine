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
package io.casehub.engine.planning.control;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.casehub.api.context.CaseContext;
import io.casehub.api.engine.PlanExecutionContext;
import io.casehub.api.engine.routing.ImplementationRoutingStrategy;
import io.casehub.api.model.Binding;
import io.casehub.api.model.CaseDefinition;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.coordination.TaskStatus;
import io.casehub.engine.planning.plan.DefaultCasePlanModel;
import io.casehub.engine.planning.plan.PlanItem;
import io.casehub.engine.planning.registry.BlackboardRegistry;
import io.casehub.engine.planning.store.NoOpPlanModelStore;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies that the dispatch budget is applied as a pre-filter on the input list before any CAS
 * operations, so items beyond the budget position are never CAS-marked. Refs casehubio/engine#1448.
 */
class DispatchBudgetPreFilterTest {

  private BlackboardRegistry registry;
  private PlanningStrategyLoopControl loopControl;
  private UUID caseId;

  @BeforeEach
  void setUp() {
    registry = new BlackboardRegistry(new NoOpPlanModelStore(), null);

    ChoreographyStrategy strategy = new ChoreographyStrategy();
    List<PlanningStrategy> strategyList = List.of(strategy);

    loopControl =
        new PlanningStrategyLoopControl(
            registry,
            new CompoundLifecycleEvaluator(),
            new CompoundStrategyDispatcher(
                id ->
                    strategyList.stream().filter(s -> s.id().equals(id)).findFirst().orElse(null)),
            List.of(),
            mock(ImplementationRoutingStrategy.class),
            null);

    caseId = UUID.randomUUID();
  }

  private Binding binding(String name) {
    Binding b = mock(Binding.class);
    when(b.getName()).thenReturn(name);
    when(b.target()).thenReturn(null);
    return b;
  }

  private PlanExecutionContext ctx(CaseDefinition def, CaseStatus status) {
    return new PlanExecutionContext(
        caseId, def, mock(CaseContext.class), status, "test-tenant", List.of(), null, null);
  }

  private CaseDefinition defWithBudget(Integer maxDispatches) {
    CaseDefinition def = mock(CaseDefinition.class);
    when(def.getMaxConcurrentDispatches()).thenReturn(maxDispatches);
    when(def.getWorkers()).thenReturn(List.of());
    return def;
  }

  private DefaultCasePlanModel plan() {
    return (DefaultCasePlanModel) registry.getOrCreate(caseId, "test-tenant");
  }

  @Test
  void budget_limits_dispatched_count() {
    PlanExecutionContext ctx = ctx(defWithBudget(2), CaseStatus.RUNNING);

    List<Binding> result =
        loopControl.select(ctx, List.of(binding("a"), binding("b"), binding("c"), binding("d")));

    assertThat(result).hasSize(2);
    assertThat(result.stream().map(Binding::getName)).containsExactly("a", "b");
  }

  @Test
  void items_beyond_budget_position_are_never_cas_marked() {
    PlanExecutionContext ctx = ctx(defWithBudget(2), CaseStatus.RUNNING);

    // Pre-add a COMPLETED plan item for binding "a". COMPLETED is terminal and not counted
    // in the active-item budget calculation, so budget remains 2. But in the CAS loop,
    // terminal items with RUNNING case status are skipped without consuming a dispatch slot.
    // Before the fix, the loop would backfill past the budget and CAS-mark "c".
    PlanItem completedItem = PlanItem.create("a", null, 0, null);
    completedItem.markRunning();
    completedItem.markCompleted();
    plan().addPlanItem(completedItem);

    loopControl.select(ctx, List.of(binding("a"), binding("b"), binding("c")));

    var planItemC = plan().findPlanItemByBindingName("c");
    assertThat(planItemC)
        .as("plan item for 'c' beyond budget position must remain PENDING")
        .isPresent();
    assertThat(planItemC.get().getStatus()).isEqualTo(TaskStatus.PENDING);
  }

  @Test
  void no_budget_dispatches_all_eligible() {
    PlanExecutionContext ctx = ctx(defWithBudget(null), CaseStatus.RUNNING);

    List<Binding> result =
        loopControl.select(ctx, List.of(binding("a"), binding("b"), binding("c")));

    assertThat(result).hasSize(3);
  }

  @Test
  void budget_exhausted_by_active_items_returns_empty() {
    PlanExecutionContext ctx = ctx(defWithBudget(2), CaseStatus.RUNNING);

    PlanItem running1 = PlanItem.create("x1", null, 0, null);
    running1.markRunning();
    plan().addPlanItem(running1);
    PlanItem running2 = PlanItem.create("x2", null, 0, null);
    running2.markRunning();
    plan().addPlanItem(running2);

    List<Binding> result = loopControl.select(ctx, List.of(binding("a"), binding("b")));

    assertThat(result).isEmpty();
  }
}
