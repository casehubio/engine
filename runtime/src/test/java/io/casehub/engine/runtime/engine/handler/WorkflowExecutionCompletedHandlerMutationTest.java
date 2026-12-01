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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.casehub.api.context.CaseContext;
import io.casehub.api.context.ContextLayer;
import io.casehub.api.context.ReadableLayer;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.spi.ActionRiskClassifier;
import io.casehub.api.spi.WorkerStatusListener;
import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.event.CaseMutation;
import io.casehub.engine.common.internal.event.MutationResult;
import io.casehub.engine.common.internal.event.WorkflowExecutionCompleted;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import io.casehub.engine.common.spi.CaseDefinitionRegistry;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.CaseMutationSubmitter;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.runtime.acl.WorkerGrantOrchestrator;
import io.casehub.engine.runtime.engine.QuiescenceTracker;
import io.casehub.engine.runtime.engine.SignalSettlementTracker;
import io.casehub.engine.runtime.memory.AgentExperienceRecorder;
import io.casehub.engine.runtime.routing.AgentGoalCompletionMarker;
import io.casehub.engine.runtime.routing.BehavioralComplianceRecorder;
import io.casehub.engine.runtime.routing.GoalOutcomeRecorder;
import io.casehub.engine.runtime.routing.GoalRevisionEvaluator;
import io.casehub.engine.runtime.routing.PersonalitySignalRecorder;
import io.casehub.engine.runtime.routing.SelectionContextStore;
import io.casehub.engine.runtime.work.CaseResumptionService;
import io.casehub.ledger.api.spi.LedgerTraceIdProvider;
import io.casehub.worker.api.Worker;
import io.casehub.worker.api.WorkerOutcome;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class WorkflowExecutionCompletedHandlerMutationTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private EventDispatcher eventDispatcher;
  private Consumer<io.casehub.engine.common.spi.event.CaseLifecycleEvent> lifecycleEventConsumer;
  private Consumer<io.casehub.engine.common.spi.event.WorkerDecisionEvent>
      workerDecisionEventConsumer;
  private EventLogRepository eventLogRepository;
  private CaseDefinitionRegistry caseDefinitionRegistry;
  private CaseResumptionService caseResumptionService;
  private WorkerStatusListener workerStatusListener;
  private LedgerTraceIdProvider traceIdProvider;
  private ActionRiskClassifier actionRiskClassifier;
  private CaseInstanceRepository caseInstanceRepository;
  private SignalSettlementTracker settlementTracker;
  private QuiescenceTracker quiescenceTracker;
  private PersonalitySignalRecorder personalitySignalRecorder;
  private GoalOutcomeRecorder goalOutcomeRecorder;
  private BehavioralComplianceRecorder behavioralComplianceRecorder;
  private AgentGoalCompletionMarker agentGoalCompletionMarker;
  private AgentExperienceRecorder agentExperienceRecorder;
  private GoalRevisionEvaluator goalRevisionEvaluator;
  private WorkerGrantOrchestrator workerGrantOrchestrator;
  private ContextOutputApplier contextOutputApplier;
  private io.casehub.platform.api.routing.StrategyResolver strategyResolver;
  private io.casehub.engine.common.spi.recovery.RecoveryCoordinator recoveryCoordinator;
  private io.casehub.api.spi.FailureClassifier failureClassifier;
  private ExpectationValidator expectationValidator;
  private io.casehub.engine.runtime.worker.FailureCritiqueService failureCritiqueService;
  private SelectionContextStore selectionContextStore;
  private CaseMutationSubmitter caseMutationSubmitter;

  private WorkflowExecutionCompletedHandler handler;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    eventDispatcher = mock(EventDispatcher.class);
    lifecycleEventConsumer = mock(Consumer.class);
    workerDecisionEventConsumer = mock(Consumer.class);
    eventLogRepository = mock(EventLogRepository.class);
    caseDefinitionRegistry = mock(CaseDefinitionRegistry.class);
    caseResumptionService = mock(CaseResumptionService.class);
    workerStatusListener = mock(WorkerStatusListener.class);
    traceIdProvider = mock(LedgerTraceIdProvider.class);
    when(traceIdProvider.currentTraceId()).thenReturn(Optional.empty());
    actionRiskClassifier = mock(ActionRiskClassifier.class);
    caseInstanceRepository = mock(CaseInstanceRepository.class);
    settlementTracker = mock(SignalSettlementTracker.class);
    quiescenceTracker = mock(QuiescenceTracker.class);
    personalitySignalRecorder = mock(PersonalitySignalRecorder.class);
    goalOutcomeRecorder = mock(GoalOutcomeRecorder.class);
    behavioralComplianceRecorder = mock(BehavioralComplianceRecorder.class);
    agentGoalCompletionMarker = mock(AgentGoalCompletionMarker.class);
    agentExperienceRecorder = mock(AgentExperienceRecorder.class);
    goalRevisionEvaluator = mock(GoalRevisionEvaluator.class);
    workerGrantOrchestrator = mock(WorkerGrantOrchestrator.class);
    contextOutputApplier = mock(ContextOutputApplier.class);
    strategyResolver = mock(io.casehub.platform.api.routing.StrategyResolver.class);
    recoveryCoordinator = mock(io.casehub.engine.common.spi.recovery.RecoveryCoordinator.class);
    failureClassifier = mock(io.casehub.api.spi.FailureClassifier.class);
    expectationValidator = mock(ExpectationValidator.class);
    failureCritiqueService = mock(io.casehub.engine.runtime.worker.FailureCritiqueService.class);
    selectionContextStore = mock(SelectionContextStore.class);
    caseMutationSubmitter = mock(CaseMutationSubmitter.class);

    when(caseMutationSubmitter.submit(any()))
        .thenReturn(new MutationResult.CompletionResult(true, UUID.randomUUID()));

    handler =
        new WorkflowExecutionCompletedHandler(
            eventDispatcher,
            lifecycleEventConsumer,
            workerDecisionEventConsumer,
            eventLogRepository,
            caseDefinitionRegistry,
            caseResumptionService,
            workerStatusListener,
            traceIdProvider,
            actionRiskClassifier,
            caseInstanceRepository,
            settlementTracker,
            quiescenceTracker,
            personalitySignalRecorder,
            goalOutcomeRecorder,
            behavioralComplianceRecorder,
            agentGoalCompletionMarker,
            agentExperienceRecorder,
            goalRevisionEvaluator,
            workerGrantOrchestrator,
            contextOutputApplier,
            strategyResolver,
            recoveryCoordinator,
            failureClassifier,
            expectationValidator,
            failureCritiqueService,
            selectionContextStore,
            Optional.empty(),
            Optional.empty(),
            List.of(),
            caseMutationSubmitter);
  }

  private CaseInstance buildCaseInstance() {
    CaseInstance instance = new CaseInstance();
    instance.setUuid(UUID.randomUUID());
    instance.tenancyId = "tenant-1";
    instance.setState(CaseStatus.RUNNING);
    CaseMetaModel metaModel = mock(CaseMetaModel.class);
    when(metaModel.getName()).thenReturn("test-case");
    instance.setCaseMetaModel(metaModel);

    CaseContext ctx = mock(CaseContext.class);
    ReadableLayer workingLayer = mock(ReadableLayer.class);
    ObjectNode emptyNode = MAPPER.createObjectNode();
    when(workingLayer.asJsonNode()).thenReturn(emptyNode);
    when(ctx.layer(ContextLayer.WORKING)).thenReturn(workingLayer);
    when(ctx.snapshot()).thenReturn(ctx);
    when(ctx.asJsonNode()).thenReturn(emptyNode);
    instance.setCaseContext(ctx);
    return instance;
  }

  private WorkflowExecutionCompleted buildSuccessEvent(CaseInstance instance) {
    Worker worker = mock(Worker.class);
    when(worker.name()).thenReturn("test-worker");
    when(worker.capabilities()).thenReturn(Set.of());
    return new WorkflowExecutionCompleted(
        instance,
        worker,
        "idempotency-1",
        Map.of("result", "value"),
        "binding-1",
        WorkerOutcome.success());
  }

  @Test
  void success_path_submits_completion_mutation() {
    CaseInstance instance = buildCaseInstance();
    WorkflowExecutionCompleted event = buildSuccessEvent(instance);

    when(contextOutputApplier.apply(any(), any(), any())).thenReturn(MAPPER.createObjectNode());

    handler.handle(event);

    ArgumentCaptor<CaseMutation> captor = ArgumentCaptor.forClass(CaseMutation.class);
    verify(caseMutationSubmitter).submit(captor.capture());
    CaseMutation mutation = captor.getValue();
    assertInstanceOf(CaseMutation.Completion.class, mutation);
    CaseMutation.Completion completion = (CaseMutation.Completion) mutation;
    assertEquals(instance.getUuid(), completion.caseId());
    assertEquals("tenant-1", completion.tenancyId());
    assertEquals("binding-1", completion.bindingName());
  }

  @Test
  void core_path_exception_propagates_from_consumer() {
    CaseInstance instance = buildCaseInstance();
    WorkflowExecutionCompleted event = buildSuccessEvent(instance);

    when(contextOutputApplier.apply(any(), any(), any()))
        .thenThrow(new RuntimeException("core failure"));

    when(caseMutationSubmitter.submit(any()))
        .thenAnswer(
            invocation -> {
              CaseMutation.Completion completion = invocation.getArgument(0);
              Consumer<CaseInstance> consumer = completion.handler();
              assertThrows(RuntimeException.class, () -> consumer.accept(instance));
              return new MutationResult.CompletionResult(true, completion.attemptId());
            });

    handler.handle(event);

    verify(caseMutationSubmitter).submit(any());
  }

  @Test
  void observer_failure_does_not_propagate_from_consumer() {
    CaseInstance instance = buildCaseInstance();
    WorkflowExecutionCompleted event = buildSuccessEvent(instance);

    when(contextOutputApplier.apply(any(), any(), any())).thenReturn(MAPPER.createObjectNode());
    doThrow(new RuntimeException("observer failure"))
        .when(personalitySignalRecorder)
        .record(any(), any(), any(), any());

    when(caseMutationSubmitter.submit(any()))
        .thenAnswer(
            invocation -> {
              CaseMutation.Completion completion = invocation.getArgument(0);
              Consumer<CaseInstance> consumer = completion.handler();
              assertDoesNotThrow(() -> consumer.accept(instance));
              return new MutationResult.CompletionResult(true, completion.attemptId());
            });

    handler.handle(event);

    verify(caseMutationSubmitter).submit(any());
    verify(contextOutputApplier).apply(any(), any(), any());
  }

  @Test
  void observer_failure_does_not_prevent_event_log_append() {
    CaseInstance instance = buildCaseInstance();
    WorkflowExecutionCompleted event = buildSuccessEvent(instance);

    when(contextOutputApplier.apply(any(), any(), any())).thenReturn(MAPPER.createObjectNode());
    doThrow(new RuntimeException("observer failure"))
        .when(agentGoalCompletionMarker)
        .markGoalsCompleted(any(), any());

    when(caseMutationSubmitter.submit(any()))
        .thenAnswer(
            invocation -> {
              CaseMutation.Completion completion = invocation.getArgument(0);
              completion.handler().accept(instance);
              return new MutationResult.CompletionResult(true, completion.attemptId());
            });

    handler.handle(event);

    verify(eventLogRepository).append(any(), eq("tenant-1"));
  }

  @Test
  void success_path_carries_attemptId_from_event() {
    CaseInstance instance = buildCaseInstance();
    Worker worker = mock(Worker.class);
    when(worker.name()).thenReturn("test-worker");
    when(worker.capabilities()).thenReturn(Set.of());
    UUID attemptId = UUID.randomUUID();
    WorkflowExecutionCompleted event =
        new WorkflowExecutionCompleted(
            instance,
            worker,
            "idempotency-1",
            Map.of("result", "value"),
            "binding-1",
            WorkerOutcome.success(),
            null,
            null,
            null,
            Map.of(),
            null,
            attemptId);

    when(contextOutputApplier.apply(any(), any(), any())).thenReturn(MAPPER.createObjectNode());

    handler.handle(event);

    ArgumentCaptor<CaseMutation> captor = ArgumentCaptor.forClass(CaseMutation.class);
    verify(caseMutationSubmitter).submit(captor.capture());
    CaseMutation.Completion completion = (CaseMutation.Completion) captor.getValue();
    assertEquals(attemptId, completion.attemptId());
  }

  @Test
  void non_success_outcome_does_not_submit_completion_mutation() {
    CaseInstance instance = buildCaseInstance();
    Worker worker = mock(Worker.class);
    when(worker.name()).thenReturn("test-worker");
    when(worker.capabilities()).thenReturn(Set.of());
    WorkflowExecutionCompleted event =
        new WorkflowExecutionCompleted(
            instance,
            worker,
            "idempotency-1",
            Map.of(),
            "binding-1",
            new WorkerOutcome.Failed<>("some reason"));

    when(failureClassifier.classify(any(), any()))
        .thenReturn(new io.casehub.api.model.FailureCategory.Infeasible("test reason"));

    handler.handle(event);

    verify(caseMutationSubmitter, never()).submit(any());
  }
}
