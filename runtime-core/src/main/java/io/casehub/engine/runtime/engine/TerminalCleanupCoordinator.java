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

import io.casehub.api.context.MutableCaseContext;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.spi.CaseChannelProvider;
import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.channel.DataChannelRegistry;
import io.casehub.engine.common.internal.convergence.ActivityTracker;
import io.casehub.engine.common.internal.event.ActionGateCancelledEvent;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseTerminatedException;
import io.casehub.engine.common.internal.observation.ContextHistoryBuffer;
import io.casehub.engine.common.internal.observation.ObservationRegistry;
import io.casehub.engine.common.internal.observation.RuleRegistry;
import io.casehub.engine.common.internal.signal.SignalRegistry;
import io.casehub.engine.common.internal.worker.scope.ScopedWorkerRegistry;
import io.casehub.engine.common.spi.recovery.CompoundLockRegistry;
import io.casehub.engine.common.spi.scheduler.WorkerExecutionManager;
import io.casehub.engine.runtime.acl.WorkerGrantOrchestrator;
import io.casehub.engine.runtime.convergence.ConvergenceDetector;
import io.casehub.engine.runtime.engine.handler.ContextOutputApplier;
import io.casehub.engine.runtime.improvement.EvolutionTimerBackstop;
import io.casehub.engine.runtime.recovery.CaseRecoveryStateRegistry;
import io.casehub.engine.runtime.scheduler.SchedulerService;
import io.casehub.engine.runtime.stigmergy.RoleTracker;
import io.casehub.engine.runtime.stigmergy.StigmergyCoordinator;
import io.casehub.engine.runtime.stigmergy.SwarmProgressTracker;
import io.casehub.engine.runtime.stigmergy.SwarmProvisioner;
import io.casehub.engine.runtime.stigmergy.TeamDetector;
import java.util.Optional;
import java.util.UUID;
import org.jboss.logging.Logger;

public class TerminalCleanupCoordinator {

  private static final Logger LOG = Logger.getLogger(TerminalCleanupCoordinator.class);

  private final CaseCompletionTracker caseCompletionTracker;
  private final CaseChannelProvider caseChannelProvider;
  private final WorkerGrantOrchestrator workerGrantOrchestrator;
  private final EventDispatcher eventDispatcher;
  private final SchedulerService schedulerService;
  private final ScopedWorkerRegistry scopedWorkerRegistry;
  private final DataChannelRegistry dataChannelRegistry;
  private final ContextOutputApplier contextOutputApplier;
  private final CaseRecoveryStateRegistry recoveryStateRegistry;
  private final CompoundLockRegistry compoundLockRegistry;
  private final ObservationRegistry observationRegistry;
  private final ContextHistoryBuffer contextHistoryBuffer;
  private final SignalRegistry signalRegistry;
  private final RuleRegistry ruleRegistry;
  private final ActivityTracker activityTracker;
  private final ConvergenceDetector convergenceDetector;
  private final Optional<StigmergyCoordinator> stigmergyCoordinator;
  private final Optional<RoleTracker> roleTracker;
  private final Optional<TeamDetector> teamDetector;
  private final Optional<SwarmProgressTracker> swarmProgressTracker;
  private final Optional<SwarmProvisioner> swarmProvisioner;
  private final EvolutionTimerBackstop evolutionTimerBackstop;
  private final WorkerExecutionManager workerExecutionManager;
  private final QuiescenceTracker quiescenceTracker;
  private final SignalSettlementTracker settlementTracker;
  private final io.casehub.engine.runtime.work.PendingWorkRegistry pendingWorkRegistry;
  private final CaseEvaluationSerializer caseEvaluationSerializer;
  private final io.casehub.engine.runtime.routing.SelectionContextStore selectionContextStore;
  private final io.casehub.engine.common.spi.recovery.ExecutionSnapshotStore executionSnapshotStore;
  private final io.casehub.engine.common.spi.recovery.PlanVersionStore planVersionStore;

  public TerminalCleanupCoordinator(
      CaseCompletionTracker caseCompletionTracker,
      CaseChannelProvider caseChannelProvider,
      WorkerGrantOrchestrator workerGrantOrchestrator,
      EventDispatcher eventDispatcher,
      SchedulerService schedulerService,
      ScopedWorkerRegistry scopedWorkerRegistry,
      DataChannelRegistry dataChannelRegistry,
      ContextOutputApplier contextOutputApplier,
      CaseRecoveryStateRegistry recoveryStateRegistry,
      CompoundLockRegistry compoundLockRegistry,
      ObservationRegistry observationRegistry,
      ContextHistoryBuffer contextHistoryBuffer,
      SignalRegistry signalRegistry,
      RuleRegistry ruleRegistry,
      ActivityTracker activityTracker,
      ConvergenceDetector convergenceDetector,
      Optional<StigmergyCoordinator> stigmergyCoordinator,
      Optional<RoleTracker> roleTracker,
      Optional<TeamDetector> teamDetector,
      Optional<SwarmProgressTracker> swarmProgressTracker,
      Optional<SwarmProvisioner> swarmProvisioner,
      EvolutionTimerBackstop evolutionTimerBackstop,
      WorkerExecutionManager workerExecutionManager,
      QuiescenceTracker quiescenceTracker,
      SignalSettlementTracker settlementTracker,
      io.casehub.engine.runtime.work.PendingWorkRegistry pendingWorkRegistry,
      CaseEvaluationSerializer caseEvaluationSerializer,
      io.casehub.engine.runtime.routing.SelectionContextStore selectionContextStore,
      io.casehub.engine.common.spi.recovery.ExecutionSnapshotStore executionSnapshotStore,
      io.casehub.engine.common.spi.recovery.PlanVersionStore planVersionStore) {
    this.caseCompletionTracker = caseCompletionTracker;
    this.caseChannelProvider = caseChannelProvider;
    this.workerGrantOrchestrator = workerGrantOrchestrator;
    this.eventDispatcher = eventDispatcher;
    this.schedulerService = schedulerService;
    this.scopedWorkerRegistry = scopedWorkerRegistry;
    this.dataChannelRegistry = dataChannelRegistry;
    this.contextOutputApplier = contextOutputApplier;
    this.recoveryStateRegistry = recoveryStateRegistry;
    this.compoundLockRegistry = compoundLockRegistry;
    this.observationRegistry = observationRegistry;
    this.contextHistoryBuffer = contextHistoryBuffer;
    this.signalRegistry = signalRegistry;
    this.ruleRegistry = ruleRegistry;
    this.activityTracker = activityTracker;
    this.convergenceDetector = convergenceDetector;
    this.stigmergyCoordinator = stigmergyCoordinator;
    this.roleTracker = roleTracker;
    this.teamDetector = teamDetector;
    this.swarmProgressTracker = swarmProgressTracker;
    this.swarmProvisioner = swarmProvisioner;
    this.evolutionTimerBackstop = evolutionTimerBackstop;
    this.workerExecutionManager = workerExecutionManager;
    this.quiescenceTracker = quiescenceTracker;
    this.settlementTracker = settlementTracker;
    this.pendingWorkRegistry = pendingWorkRegistry;
    this.caseEvaluationSerializer = caseEvaluationSerializer;
    this.selectionContextStore = selectionContextStore;
    this.executionSnapshotStore = executionSnapshotStore;
    this.planVersionStore = planVersionStore;
  }

  public void cleanup(UUID caseId, CaseInstance caseInstance, CaseStatus terminalStatus) {
    safeRun(
        "completionTracker",
        caseId,
        () -> {
          if (terminalStatus == CaseStatus.COMPLETED) {
            caseCompletionTracker.complete(caseId, caseInstance.getCaseContext().snapshot());
          } else {
            caseCompletionTracker.completeExceptionally(
                caseId, new CaseTerminatedException(caseId, terminalStatus));
          }
        });
    safeRun("completionTracker.remove", caseId, () -> caseCompletionTracker.remove(caseId));
    safeRun("caseEvaluationSerializer", caseId, () -> caseEvaluationSerializer.evict(caseId));
    safeRun(
        "channelProvider",
        caseId,
        () -> caseChannelProvider.listChannels(caseId).forEach(caseChannelProvider::closeChannel));
    safeRun("workerGrantOrchestrator", caseId, () -> workerGrantOrchestrator.revokeForCase(caseId));
    safeRun(
        "actionGateCancellation",
        caseId,
        () -> {
          if (caseInstance.getPendingActionGate() != null) {
            eventDispatcher.dispatch(
                new ActionGateCancelledEvent(
                    caseId, caseInstance.tenancyId, caseInstance.getPendingActionGate().gateId()));
          }
        });
    safeRun(
        "workerExecutionManager", caseId, () -> workerExecutionManager.cancel(caseId, null, null));
    safeRun("schedulerService", caseId, () -> schedulerService.cancelAllTriggers(caseId));
    safeRun("scopedWorkerRegistry", caseId, () -> scopedWorkerRegistry.terminateByCase(caseId));
    safeRun("dataChannelRegistry", caseId, () -> dataChannelRegistry.closeByCase(caseId));
    safeRun("contextOutputApplier", caseId, () -> contextOutputApplier.evict(caseId));
    safeRun("recoveryStateRegistry", caseId, () -> recoveryStateRegistry.evict(caseId));
    safeRun("compoundLockRegistry", caseId, () -> compoundLockRegistry.cleanForCase(caseId));
    safeRun("observationRegistry", caseId, () -> observationRegistry.unregisterByCase(caseId));
    safeRun("contextHistoryBuffer", caseId, () -> contextHistoryBuffer.evict(caseId));
    safeRun("signalRegistry", caseId, () -> signalRegistry.evictByCase(caseId));
    safeRun("ruleRegistry", caseId, () -> ruleRegistry.evictByCase(caseId));
    safeRun("activityTracker", caseId, () -> activityTracker.evictByCase(caseId));
    safeRun("convergenceDetector", caseId, () -> convergenceDetector.evictByCase(caseId));
    safeRun("evolutionTimerBackstop", caseId, () -> evolutionTimerBackstop.unregister(caseId));
    safeRun(
        "stigmergyCoordinator",
        caseId,
        () -> stigmergyCoordinator.ifPresent(s -> s.evictByCase(caseId)));
    safeRun("roleTracker", caseId, () -> roleTracker.ifPresent(r -> r.evictByCase(caseId)));
    safeRun("teamDetector", caseId, () -> teamDetector.ifPresent(t -> t.evictByCase(caseId)));
    safeRun(
        "swarmProgressTracker",
        caseId,
        () -> swarmProgressTracker.ifPresent(s -> s.evictByCase(caseId)));
    safeRun(
        "swarmProvisioner", caseId, () -> swarmProvisioner.ifPresent(s -> s.evictByCase(caseId)));
    safeRun("selectionContextStore", caseId, () -> selectionContextStore.evictByCase(caseId));
    safeRun("executionSnapshotStore", caseId, () -> executionSnapshotStore.evict(caseId));
    safeRun("planVersionStore", caseId, () -> planVersionStore.evict(caseId));
    safeRun(
        "caseContext",
        caseId,
        () -> {
          if (caseInstance.getCaseContext() instanceof MutableCaseContext mctx) {
            mctx.close();
          }
        });
    safeRun(
        "pendingWorkRegistry",
        caseId,
        () -> pendingWorkRegistry.completeExceptionallyForCase(caseId));
    safeRun("quiescenceTracker", caseId, () -> quiescenceTracker.onEvaluationDrained(caseId));
    safeRun("settlementTracker", caseId, () -> settlementTracker.completePendingWithError(caseId));
  }

  private void safeRun(String component, UUID caseId, Runnable action) {
    try {
      action.run();
    } catch (Exception e) {
      LOG.warnf(e, "Terminal cleanup failed for %s, caseId=%s — continuing", component, caseId);
    }
  }
}
