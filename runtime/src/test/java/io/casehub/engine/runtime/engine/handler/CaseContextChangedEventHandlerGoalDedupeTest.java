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
package io.casehub.engine.runtime.engine.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.casehub.api.context.CaseContext;
import io.casehub.api.context.ContextLayer;
import io.casehub.api.context.ReadableLayer;
import io.casehub.api.engine.ExpressionEngineRegistry;
import io.casehub.api.engine.LoopControl;
import io.casehub.api.model.CaseDefinition;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.Goal;
import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.event.CaseContextChangedEvent;
import io.casehub.engine.common.internal.event.GoalReachedEvent;
import io.casehub.engine.common.internal.jq.JQEvaluator;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import io.casehub.engine.common.spi.CaseDefinitionRegistry;
import io.casehub.engine.common.spi.PlanModelStore;
import io.casehub.platform.api.expression.ExpressionEvaluator;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CaseContextChangedEventHandlerGoalDedupeTest {

  @Mock JQEvaluator jqEvaluator;
  @Mock CaseDefinitionRegistry caseDefinitionRegistry;
  @Mock ExpressionEngineRegistry expressionEngineRegistry;
  @Mock LoopControl loopControl;
  @Mock io.casehub.ledger.api.spi.LedgerTraceIdProvider traceIdProvider;
  @Mock io.casehub.engine.runtime.engine.CaseEvaluationSerializer evaluationSerializer;

  private final List<Object> dispatched = new ArrayList<>();
  private CaseContextChangedEventHandler handler;
  private CaseInstance caseInstance;
  private CaseDefinition currentDefinition;

  @BeforeEach
  void setUp() {
    EventDispatcher eventDispatcher = dispatched::add;

    handler =
        new CaseContextChangedEventHandler(
            eventDispatcher,
            jqEvaluator,
            caseDefinitionRegistry,
            expressionEngineRegistry,
            loopControl,
            mock(io.casehub.platform.api.routing.StrategyResolver.class),
            new io.casehub.engine.runtime.routing.AgentCandidateFactory(
                new CaseContextChangedEventHandlerRoutingTest.TestStrategyResolver()),
            mock(io.casehub.engine.common.spi.scheduler.WorkerExecutionManager.class),
            mock(io.casehub.eidos.api.CapabilityHealth.class),
            mock(io.casehub.api.spi.WorkerContextProvider.class),
            mock(io.casehub.api.spi.WorkerProvisioner.class),
            e -> {},
            traceIdProvider,
            mock(io.casehub.engine.runtime.routing.CbrRetrievalService.class),
            mock(io.casehub.engine.common.internal.context.BridgeResolver.class),
            mock(io.casehub.engine.runtime.engine.SignalSettlementTracker.class),
            mock(io.casehub.engine.runtime.acl.WorkerGrantOrchestrator.class),
            mock(java.util.concurrent.ExecutorService.class),
            evaluationSerializer,
            mock(io.casehub.engine.runtime.engine.QuiescenceTracker.class),
            mock(io.casehub.engine.common.internal.worker.scope.ScopedWorkerRegistry.class),
            mock(io.casehub.engine.runtime.routing.SelectionContextStore.class),
            mock(io.casehub.api.spi.DispatchBudget.class),
            mock(PlanModelStore.class),
            e -> {},
            java.util.Optional.empty(),
            mock(io.casehub.engine.common.internal.observation.ObservationRegistry.class),
            mock(io.casehub.engine.common.internal.observation.ContextHistoryBuffer.class),
            mock(io.casehub.engine.common.internal.signal.SignalRegistry.class),
            mock(io.casehub.engine.common.internal.observation.RuleRegistry.class),
            mock(io.casehub.engine.common.internal.convergence.ActivityTracker.class),
            mock(io.casehub.engine.runtime.convergence.ConvergenceDetector.class),
            mock(io.casehub.engine.runtime.convergence.BudgetEnforcer.class),
            java.util.Optional.empty(),
            java.util.Optional.empty(),
            java.util.Optional.empty(),
            java.util.Optional.empty(),
            java.util.Optional.empty(),
            new io.casehub.engine.runtime.improvement.EvolutionTicker(),
            new io.casehub.engine.runtime.improvement.EvolutionTimerBackstop());

    CaseMetaModel metaModel = mock(CaseMetaModel.class);

    CaseContext ctx = mock(CaseContext.class);
    ReadableLayer workingLayer = mock(ReadableLayer.class);
    when(workingLayer.asJsonNode())
        .thenReturn(com.fasterxml.jackson.databind.node.NullNode.instance);
    when(ctx.layer(ContextLayer.WORKING)).thenReturn(workingLayer);
    when(ctx.asJsonNode()).thenReturn(com.fasterxml.jackson.databind.node.NullNode.instance);
    when(ctx.snapshot()).thenReturn(ctx);

    caseInstance = new CaseInstance();
    caseInstance.setUuid(UUID.randomUUID());
    caseInstance.setState(CaseStatus.RUNNING);
    caseInstance.setCaseMetaModel(metaModel);
    caseInstance.setCaseContext(ctx);
    caseInstance.tenancyId = "tenant-1";

    when(caseDefinitionRegistry.getCaseDefinition(metaModel)).thenAnswer(inv -> currentDefinition);

    org.mockito.Mockito.doAnswer(
            inv -> {
              io.casehub.engine.common.internal.event.CaseMutation mutation = inv.getArgument(0);
              if (mutation
                  instanceof io.casehub.engine.common.internal.event.CaseMutation.Evaluation eval) {
                eval.evaluator().accept(caseInstance);
              }
              return new io.casehub.engine.common.internal.event.MutationResult.EvaluationResult(
                  java.util.Set.of());
            })
        .when(evaluationSerializer)
        .submit(any(io.casehub.engine.common.internal.event.CaseMutation.class));

    when(traceIdProvider.currentTraceId()).thenReturn(java.util.Optional.empty());
  }

  private void invokeHandle() {
    dispatched.clear();
    handler.handle(
        new CaseContextChangedEvent(
            caseInstance, caseInstance.getCaseContext(), ContextLayer.WORKING));
  }

  private long goalReachedEventCount() {
    return dispatched.stream().filter(e -> e instanceof GoalReachedEvent).count();
  }

  @Test
  void goalReached_secondCycle_doesNotRefire() {
    ExpressionEvaluator alwaysTrue = mock(ExpressionEvaluator.class);
    when(expressionEngineRegistry.evaluate(any(ExpressionEvaluator.class), any(CaseContext.class)))
        .thenReturn(true);

    Goal goal = mock(Goal.class);
    when(goal.getName()).thenReturn("goal-1");
    when(goal.getCondition()).thenReturn(alwaysTrue);

    currentDefinition =
        CaseDefinition.builder().namespace("test").name("Test").version("1.0").goals(goal).build();

    invokeHandle();
    assertEquals(1, goalReachedEventCount(), "First cycle should fire GoalReachedEvent");

    invokeHandle();
    assertEquals(0, goalReachedEventCount(), "Second cycle should NOT re-fire GoalReachedEvent");
  }

  @Test
  void multipleGoals_onlyNewOnesFireOnSecondCycle() {
    ExpressionEvaluator alwaysTrue = mock(ExpressionEvaluator.class);
    ExpressionEvaluator initiallyFalse = mock(ExpressionEvaluator.class);

    when(expressionEngineRegistry.evaluate(any(ExpressionEvaluator.class), any(CaseContext.class)))
        .thenReturn(true);
    when(expressionEngineRegistry.evaluate(eq(initiallyFalse), any(CaseContext.class)))
        .thenReturn(false);

    Goal goal1 = mock(Goal.class);
    when(goal1.getName()).thenReturn("goal-1");
    when(goal1.getCondition()).thenReturn(alwaysTrue);

    Goal goal2 = mock(Goal.class);
    when(goal2.getName()).thenReturn("goal-2");
    when(goal2.getCondition()).thenReturn(initiallyFalse);

    currentDefinition =
        CaseDefinition.builder()
            .namespace("test")
            .name("Test")
            .version("1.0")
            .goals(goal1, goal2)
            .build();

    invokeHandle();
    assertEquals(1, goalReachedEventCount(), "First cycle: only goal-1 fires");
    GoalReachedEvent firstEvent =
        dispatched.stream()
            .filter(e -> e instanceof GoalReachedEvent)
            .map(e -> (GoalReachedEvent) e)
            .findFirst()
            .orElseThrow();
    assertEquals(1, firstEvent.goals().size());
    assertEquals("goal-1", firstEvent.goals().get(0).getName());

    when(expressionEngineRegistry.evaluate(eq(initiallyFalse), any(CaseContext.class)))
        .thenReturn(true);

    invokeHandle();
    assertEquals(1, goalReachedEventCount(), "Second cycle: only goal-2 fires (goal-1 deduped)");
    GoalReachedEvent secondEvent =
        dispatched.stream()
            .filter(e -> e instanceof GoalReachedEvent)
            .map(e -> (GoalReachedEvent) e)
            .findFirst()
            .orElseThrow();
    assertEquals(1, secondEvent.goals().size());
    assertEquals("goal-2", secondEvent.goals().get(0).getName());
  }
}
