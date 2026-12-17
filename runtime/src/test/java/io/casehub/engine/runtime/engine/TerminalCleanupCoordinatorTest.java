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
package io.casehub.engine.runtime.engine;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.casehub.api.context.CaseContext;
import io.casehub.api.context.MutableCaseContext;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.spi.CaseChannelProvider;
import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.channel.DataChannelRegistry;
import io.casehub.engine.common.internal.convergence.ActivityTracker;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.observation.ContextHistoryBuffer;
import io.casehub.engine.common.internal.observation.ObservationRegistry;
import io.casehub.engine.common.internal.observation.RuleRegistry;
import io.casehub.engine.common.internal.signal.SignalRegistry;
import io.casehub.engine.common.internal.worker.scope.ScopedWorkerRegistry;
import io.casehub.engine.common.spi.recovery.CompoundLockRegistry;
import io.casehub.engine.runtime.acl.WorkerGrantOrchestrator;
import io.casehub.engine.runtime.convergence.ConvergenceDetector;
import io.casehub.engine.runtime.engine.handler.ContextOutputApplier;
import io.casehub.engine.runtime.improvement.EvolutionTimerBackstop;
import io.casehub.engine.runtime.recovery.CaseRecoveryStateRegistry;
import io.casehub.engine.runtime.scheduler.SchedulerService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TerminalCleanupCoordinatorTest {

  private CaseCompletionTracker caseCompletionTracker;
  private CaseChannelProvider caseChannelProvider;
  private WorkerGrantOrchestrator workerGrantOrchestrator;
  private EventDispatcher eventDispatcher;
  private SchedulerService schedulerService;
  private ScopedWorkerRegistry scopedWorkerRegistry;
  private DataChannelRegistry dataChannelRegistry;
  private ContextOutputApplier contextOutputApplier;
  private CaseRecoveryStateRegistry recoveryStateRegistry;
  private CompoundLockRegistry compoundLockRegistry;
  private ObservationRegistry observationRegistry;
  private ContextHistoryBuffer contextHistoryBuffer;
  private SignalRegistry signalRegistry;
  private RuleRegistry ruleRegistry;
  private ActivityTracker activityTracker;
  private ConvergenceDetector convergenceDetector;
  private EvolutionTimerBackstop evolutionTimerBackstop;
  private QuiescenceTracker quiescenceTracker;
  private SignalSettlementTracker settlementTracker;
  private TerminalCleanupCoordinator coordinator;
  private CaseEvaluationSerializer caseEvaluationSerializer;
  private io.casehub.engine.runtime.routing.SelectionContextStore selectionContextStore;
  private io.casehub.engine.common.spi.recovery.ExecutionSnapshotStore executionSnapshotStore;
  private io.casehub.engine.common.spi.recovery.PlanVersionStore planVersionStore;

  @BeforeEach
  void setUp() {
    caseCompletionTracker = mock(CaseCompletionTracker.class);
    caseChannelProvider = mock(CaseChannelProvider.class);
    workerGrantOrchestrator = mock(WorkerGrantOrchestrator.class);
    eventDispatcher = mock(EventDispatcher.class);
    schedulerService = mock(SchedulerService.class);
    scopedWorkerRegistry = mock(ScopedWorkerRegistry.class);
    dataChannelRegistry = mock(DataChannelRegistry.class);
    contextOutputApplier = mock(ContextOutputApplier.class);
    recoveryStateRegistry = mock(CaseRecoveryStateRegistry.class);
    compoundLockRegistry = mock(CompoundLockRegistry.class);
    observationRegistry = mock(ObservationRegistry.class);
    contextHistoryBuffer = mock(ContextHistoryBuffer.class);
    signalRegistry = mock(SignalRegistry.class);
    ruleRegistry = mock(RuleRegistry.class);
    activityTracker = mock(ActivityTracker.class);
    convergenceDetector = mock(ConvergenceDetector.class);
    evolutionTimerBackstop = mock(EvolutionTimerBackstop.class);
    quiescenceTracker = mock(QuiescenceTracker.class);
    settlementTracker = mock(SignalSettlementTracker.class);
    caseEvaluationSerializer = mock(CaseEvaluationSerializer.class);
    selectionContextStore = mock(io.casehub.engine.runtime.routing.SelectionContextStore.class);
    executionSnapshotStore =
        mock(io.casehub.engine.common.spi.recovery.ExecutionSnapshotStore.class);
    planVersionStore = mock(io.casehub.engine.common.spi.recovery.PlanVersionStore.class);

    when(caseChannelProvider.listChannels(any())).thenReturn(java.util.Collections.emptyList());

    coordinator =
        new TerminalCleanupCoordinator(
            caseCompletionTracker,
            caseChannelProvider,
            workerGrantOrchestrator,
            eventDispatcher,
            schedulerService,
            scopedWorkerRegistry,
            dataChannelRegistry,
            contextOutputApplier,
            recoveryStateRegistry,
            compoundLockRegistry,
            observationRegistry,
            contextHistoryBuffer,
            signalRegistry,
            ruleRegistry,
            activityTracker,
            convergenceDetector,
            java.util.Optional.empty(),
            java.util.Optional.empty(),
            java.util.Optional.empty(),
            java.util.Optional.empty(),
            java.util.Optional.empty(),
            evolutionTimerBackstop,
            mock(io.casehub.engine.common.spi.scheduler.WorkerExecutionManager.class),
            quiescenceTracker,
            settlementTracker,
            mock(io.casehub.engine.runtime.work.PendingWorkRegistry.class),
            caseEvaluationSerializer,
            selectionContextStore,
            executionSnapshotStore,
            planVersionStore);
  }

  @Test
  void cleanup_completed_case_calls_completion_tracker_complete() {
    CaseInstance instance = new CaseInstance();
    instance.setUuid(UUID.randomUUID());
    CaseContext ctx = mock(CaseContext.class);
    when(ctx.snapshot()).thenReturn(ctx);
    instance.setCaseContext(ctx);

    coordinator.cleanup(instance.getUuid(), instance, CaseStatus.COMPLETED);

    verify(caseCompletionTracker).complete(eq(instance.getUuid()), any());
  }

  @Test
  void cleanup_faulted_case_calls_completion_tracker_exceptionally() {
    CaseInstance instance = new CaseInstance();
    instance.setUuid(UUID.randomUUID());
    CaseContext ctx = mock(CaseContext.class);
    when(ctx.snapshot()).thenReturn(ctx);
    instance.setCaseContext(ctx);

    coordinator.cleanup(instance.getUuid(), instance, CaseStatus.FAULTED);

    verify(caseCompletionTracker).completeExceptionally(eq(instance.getUuid()), any());
  }

  @Test
  void cleanup_calls_all_eviction_methods() {
    CaseInstance instance = new CaseInstance();
    UUID caseId = UUID.randomUUID();
    instance.setUuid(caseId);
    CaseContext ctx = mock(CaseContext.class);
    when(ctx.snapshot()).thenReturn(ctx);
    instance.setCaseContext(ctx);

    coordinator.cleanup(caseId, instance, CaseStatus.COMPLETED);

    verify(workerGrantOrchestrator).revokeForCase(caseId);
    verify(schedulerService).cancelAllTriggers(caseId);
    verify(scopedWorkerRegistry).terminateByCase(caseId);
    verify(dataChannelRegistry).closeByCase(caseId);
    verify(contextOutputApplier).evict(caseId);
    verify(recoveryStateRegistry).evict(caseId);
    verify(compoundLockRegistry).cleanForCase(caseId);
    verify(observationRegistry).unregisterByCase(caseId);
    verify(contextHistoryBuffer).evict(caseId);
    verify(signalRegistry).evictByCase(caseId);
    verify(ruleRegistry).evictByCase(caseId);
    verify(activityTracker).evictByCase(caseId);
    verify(convergenceDetector).evictByCase(caseId);
    verify(evolutionTimerBackstop).unregister(caseId);
    verify(quiescenceTracker).onEvaluationDrained(caseId);
    verify(settlementTracker).completePendingWithError(caseId);
  }

  @Test
  void cleanup_continues_on_individual_failure() {
    CaseInstance instance = new CaseInstance();
    UUID caseId = UUID.randomUUID();
    instance.setUuid(caseId);
    CaseContext ctx = mock(CaseContext.class);
    when(ctx.snapshot()).thenReturn(ctx);
    instance.setCaseContext(ctx);

    doThrow(new RuntimeException("boom")).when(workerGrantOrchestrator).revokeForCase(any());
    doThrow(new RuntimeException("boom")).when(schedulerService).cancelAllTriggers(any());

    assertDoesNotThrow(() -> coordinator.cleanup(caseId, instance, CaseStatus.FAULTED));

    verify(scopedWorkerRegistry).terminateByCase(caseId);
    verify(dataChannelRegistry).closeByCase(caseId);
    verify(signalRegistry).evictByCase(caseId);
    verify(quiescenceTracker).onEvaluationDrained(caseId);
    verify(settlementTracker).completePendingWithError(caseId);
  }

  @Test
  void cleanup_closes_mutable_case_context() {
    CaseInstance instance = new CaseInstance();
    instance.setUuid(UUID.randomUUID());
    MutableCaseContext mctx = mock(MutableCaseContext.class);
    when(mctx.snapshot()).thenReturn(mock(CaseContext.class));
    instance.setCaseContext(mctx);

    coordinator.cleanup(instance.getUuid(), instance, CaseStatus.COMPLETED);

    verify(mctx).close();
  }

  @Test
  void cleanup_dispatches_action_gate_cancelled_when_pending() {
    CaseInstance instance = new CaseInstance();
    UUID caseId = UUID.randomUUID();
    instance.setUuid(caseId);
    instance.tenancyId = "tenant-1";
    CaseContext ctx = mock(CaseContext.class);
    when(ctx.snapshot()).thenReturn(ctx);
    instance.setCaseContext(ctx);

    var pendingGate = mock(io.casehub.engine.common.internal.model.PendingActionGate.class);
    when(pendingGate.gateId()).thenReturn(42L);
    instance.setPendingActionGate(pendingGate);

    coordinator.cleanup(caseId, instance, CaseStatus.FAULTED);

    verify(eventDispatcher)
        .dispatch(any(io.casehub.engine.common.internal.event.ActionGateCancelledEvent.class));
  }

  @Test
  void cleanup_evicts_new_stores() {
    CaseInstance instance = new CaseInstance();
    UUID caseId = UUID.randomUUID();
    instance.setUuid(caseId);
    CaseContext ctx = mock(CaseContext.class);
    when(ctx.snapshot()).thenReturn(ctx);
    instance.setCaseContext(ctx);

    coordinator.cleanup(caseId, instance, CaseStatus.COMPLETED);

    verify(caseEvaluationSerializer).evict(caseId);
    verify(selectionContextStore).evictByCase(caseId);
    verify(executionSnapshotStore).evict(caseId);
    verify(planVersionStore).evict(caseId);
    verify(caseCompletionTracker).remove(caseId);
  }
}
