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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import org.jboss.logging.Logger;

public class CaseEvaluationSerializer
    implements io.casehub.engine.common.spi.CaseMutationSubmitter,
        io.casehub.engine.common.spi.Resettable {

  private static final Logger LOG = Logger.getLogger(CaseEvaluationSerializer.class);
  private static final int MAX_TRANSIENT_RETRIES = 3;

  private final QuiescenceTracker quiescenceTracker;
  private final SignalSettlementTracker settlementTracker;
  private final io.casehub.engine.runtime.engine.loader.CaseInstanceLoader loader;
  private final TerminalCleanupCoordinator terminalCleanupCoordinator;
  private final io.casehub.api.spi.event.EventDispatcher eventDispatcher;
  private final io.casehub.engine.common.spi.CaseInstanceRepository caseInstanceRepository;
  private final io.casehub.engine.common.spi.EventLogRepository eventLogRepository;

  private final ConcurrentHashMap<UUID, CaseGate> gates = new ConcurrentHashMap<>();
  private final ReentrantLock lifecycleLock = new ReentrantLock(true);
  private final Condition evaluationsDrained = lifecycleLock.newCondition();
  private int activeEvaluations;
  private boolean resetting;

  public CaseEvaluationSerializer(QuiescenceTracker quiescenceTracker) {
    this(quiescenceTracker, null, null, null, null, null, null);
  }

  public CaseEvaluationSerializer(
      QuiescenceTracker quiescenceTracker,
      SignalSettlementTracker settlementTracker,
      io.casehub.engine.runtime.engine.loader.CaseInstanceLoader loader,
      TerminalCleanupCoordinator terminalCleanupCoordinator,
      io.casehub.api.spi.event.EventDispatcher eventDispatcher,
      io.casehub.engine.common.spi.CaseInstanceRepository caseInstanceRepository,
      io.casehub.engine.common.spi.EventLogRepository eventLogRepository) {
    this.quiescenceTracker = quiescenceTracker;
    this.settlementTracker = settlementTracker;
    this.loader = loader;
    this.terminalCleanupCoordinator = terminalCleanupCoordinator;
    this.eventDispatcher = eventDispatcher;
    this.caseInstanceRepository = caseInstanceRepository;
    this.eventLogRepository = eventLogRepository;
  }

  @Override
  public io.casehub.engine.common.internal.event.MutationResult submit(
      io.casehub.engine.common.internal.event.CaseMutation mutation) {
    UUID caseId = mutation.caseId();
    CaseGate gate;
    boolean runNow = false;
    lifecycleLock.lock();
    try {
      while (resetting) {
        evaluationsDrained.awaitUninterruptibly();
      }
      gate = gates.computeIfAbsent(caseId, CaseGate::new);
      if (gate.evaluating) {
        gate.pendingMutations.addLast(mutation);
        if (mutation instanceof io.casehub.engine.common.internal.event.CaseMutation.Evaluation e
            && e.signalId() != null) {
          gate.pendingSignalIds.add(e.signalId());
        }
        return new io.casehub.engine.common.internal.event.MutationResult.Queued(caseId);
      }
      gate.evaluating = true;
      activeEvaluations++;
      runNow = true;
    } finally {
      lifecycleLock.unlock();
    }

    io.casehub.engine.common.internal.event.MutationResult result = null;
    if (runNow) {
      try {
        result = executeMutation(gate, mutation);
      } finally {
        drainPendingMutations(caseId, gate);
      }
    }
    return result;
  }

  @Override
  public void registerAttempt(UUID caseId, String bindingName, UUID attemptId) {
    lifecycleLock.lock();
    try {
      CaseGate gate = gates.computeIfAbsent(caseId, CaseGate::new);
      gate.currentAttempts.put(bindingName, attemptId);
    } finally {
      lifecycleLock.unlock();
    }
  }

  @Deprecated
  public Set<UUID> submit(UUID caseId, Runnable evaluator, UUID signalId) {
    CaseGate gate;
    boolean runNow = false;
    lifecycleLock.lock();
    try {
      while (resetting) {
        evaluationsDrained.awaitUninterruptibly();
      }
      gate = gates.computeIfAbsent(caseId, CaseGate::new);
      if (gate.evaluating) {
        gate.pendingEvaluators.addLast(evaluator);
        if (signalId != null) {
          gate.pendingSignalIds.add(signalId);
        }
        return Set.of();
      }
      gate.evaluating = true;
      activeEvaluations++;
      runNow = true;
    } finally {
      lifecycleLock.unlock();
    }

    Set<UUID> allSignalIds = signalId != null ? new HashSet<>(Set.of(signalId)) : new HashSet<>();

    if (runNow) {
      try {
        runEvaluator(caseId, evaluator, false);
      } finally {
        Set<UUID> drainedSignals = drainPending(caseId, gate);
        allSignalIds.addAll(drainedSignals);
      }
    }

    return allSignalIds;
  }

  public void evict(UUID caseId) {
    lifecycleLock.lock();
    try {
      CaseGate gate = gates.get(caseId);
      if (gate == null) {
        if (loader != null) {
          loader.evict(caseId);
        }
        return;
      }
      if (gate.evaluating) {
        gate.evictWhenDrained = true;
      } else {
        gates.remove(caseId, gate);
        if (loader != null) {
          loader.evict(caseId);
        }
      }
    } finally {
      lifecycleLock.unlock();
    }
  }

  @Override
  public void reset() {
    lifecycleLock.lock();
    try {
      resetting = true;
      while (activeEvaluations > 0) {
        evaluationsDrained.awaitUninterruptibly();
      }
      gates.clear();
      resetting = false;
      evaluationsDrained.signalAll();
    } finally {
      lifecycleLock.unlock();
    }
  }

  private io.casehub.engine.common.internal.event.MutationResult executeMutation(
      CaseGate gate, io.casehub.engine.common.internal.event.CaseMutation mutation) {
    UUID caseId = mutation.caseId();

    io.casehub.engine.common.internal.event.MutationResult preCheck = preValidate(gate, mutation);
    if (preCheck != null) {
      return preCheck;
    }

    io.casehub.engine.common.internal.model.CaseInstance caseInstance =
        loader.require(caseId, mutation.tenancyId());
    if (gate.lastKnownStatus == null) {
      gate.lastKnownStatus = caseInstance.getState();
    }

    io.casehub.engine.common.internal.event.MutationResult postLoadCheck =
        preValidate(gate, mutation);
    if (postLoadCheck != null) {
      return postLoadCheck;
    }

    try {
      runMutationHandler(mutation, caseInstance);

      gate.lastKnownStatus = caseInstance.getState();

      if (mutation instanceof io.casehub.engine.common.internal.event.CaseMutation.Evaluation e
          && e.signalId() != null
          && settlementTracker != null) {
        settlementTracker.markFullyDispatched(e.signalId());
      }

      if (caseInstanceRepository != null) {
        try {
          caseInstanceRepository.updateContextSnapshot(caseInstance, mutation.tenancyId());
        } catch (Exception snapshotEx) {
          LOG.warnf(
              snapshotEx,
              "Context snapshot persistence failed for caseId=%s — in-memory state is current",
              caseId);
        }
      }

      return buildSuccessResult(mutation);
    } catch (io.casehub.engine.common.internal.model.CaseTerminatedException e) {
      LOG.infof("Terminal race for caseId=%s: %s", caseId, e.getMessage());
      return buildSuccessResult(mutation);
    } catch (Exception e) {
      LOG.errorf(e, "Core path failure for caseId=%s, faulting case", caseId);
      faultCase(gate, caseInstance, mutation.tenancyId(), e);
      return buildSuccessResult(mutation);
    }
  }

  private io.casehub.engine.common.internal.event.MutationResult preValidate(
      CaseGate gate, io.casehub.engine.common.internal.event.CaseMutation mutation) {
    if (mutation instanceof io.casehub.engine.common.internal.event.CaseMutation.Completion c) {
      UUID current = gate.currentAttempts.get(c.bindingName());
      if (current != null && !current.equals(c.attemptId())) {
        LOG.infof(
            "Stale completion for caseId=%s binding=%s: attempt=%s, current=%s",
            c.caseId(), c.bindingName(), c.attemptId(), current);
        if (eventLogRepository != null) {
          try {
            io.casehub.engine.common.internal.history.EventLog eventLog =
                new io.casehub.engine.common.internal.history.EventLog();
            eventLog.setCaseId(c.caseId());
            eventLog.setEventType(
                io.casehub.api.model.event.CaseHubEventType.WORKER_COMPLETION_STALE);
            eventLog.setStreamType(io.casehub.api.model.event.EventStreamType.CASE);
            eventLog.setTimestamp(java.time.Instant.now());
            eventLog.setWorkerId(c.bindingName());
            com.fasterxml.jackson.databind.node.ObjectNode metadata =
                io.casehub.engine.common.internal.utils.EngineMappers.defaultMapper()
                    .createObjectNode()
                    .put("staleAttemptId", c.attemptId().toString())
                    .put("currentAttemptId", current.toString());
            eventLog.setMetadata(metadata);
            eventLogRepository.append(eventLog, c.tenancyId());
          } catch (Exception e) {
            LOG.warnf(
                e, "Failed to persist WORKER_COMPLETION_STALE event for caseId=%s", c.caseId());
          }
        }
        return new io.casehub.engine.common.internal.event.MutationResult.CompletionResult(
            false, c.attemptId());
      }
    }

    if (mutation instanceof io.casehub.engine.common.internal.event.CaseMutation.Timeout t) {
      UUID current = gate.currentAttempts.get(t.bindingName());
      if (current != null && !current.equals(t.attemptId())) {
        return new io.casehub.engine.common.internal.event.MutationResult.TimeoutResult(false);
      }
    }

    if (mutation instanceof io.casehub.engine.common.internal.event.CaseMutation.StatusChange sc) {
      if (sc.expectedOldStatus() != null
          && gate.lastKnownStatus != null
          && sc.expectedOldStatus() != gate.lastKnownStatus) {
        return new io.casehub.engine.common.internal.event.MutationResult.Rejected(
            "state mismatch: expected "
                + sc.expectedOldStatus()
                + ", actual "
                + gate.lastKnownStatus);
      }
    }

    if (gate.lastKnownStatus != null
        && gate.lastKnownStatus.isTerminal()
        && !(mutation
            instanceof io.casehub.engine.common.internal.event.CaseMutation.StatusChange)) {
      return new io.casehub.engine.common.internal.event.MutationResult.Rejected(
          "case is terminal: " + gate.lastKnownStatus);
    }

    return null;
  }

  private void faultCase(
      CaseGate gate,
      io.casehub.engine.common.internal.model.CaseInstance caseInstance,
      String tenancyId,
      Exception cause) {
    String oldStatus = caseInstance.getState().name();
    caseInstance.trySetTerminalState(io.casehub.api.model.CaseStatus.FAULTED);
    gate.lastKnownStatus = io.casehub.api.model.CaseStatus.FAULTED;

    if (caseInstanceRepository != null) {
      try {
        io.casehub.engine.common.internal.history.EventLog eventLog =
            new io.casehub.engine.common.internal.history.EventLog();
        eventLog.setCaseId(caseInstance.getUuid());
        eventLog.setEventType(io.casehub.api.model.event.CaseHubEventType.CASE_FAULTED);
        eventLog.setStreamType(io.casehub.api.model.event.EventStreamType.CASE);
        eventLog.setTimestamp(java.time.Instant.now());
        com.fasterxml.jackson.databind.node.ObjectNode metadata =
            io.casehub.engine.common.internal.utils.EngineMappers.defaultMapper()
                .createObjectNode()
                .put("cause", cause.getMessage());
        eventLog.setMetadata(metadata);
        caseInstanceRepository.updateStateAndAppendEvent(caseInstance, eventLog, tenancyId);
      } catch (Exception e) {
        LOG.errorf(e, "Failed to persist FAULTED state for caseId=%s", caseInstance.getUuid());
      }
    }

    if (terminalCleanupCoordinator != null) {
      try {
        terminalCleanupCoordinator.cleanup(
            caseInstance.getUuid(), caseInstance, io.casehub.api.model.CaseStatus.FAULTED);
      } catch (Exception e) {
        LOG.errorf(e, "Terminal cleanup failed for caseId=%s", caseInstance.getUuid());
      }
    }

    if (eventDispatcher != null) {
      try {
        eventDispatcher.dispatch(
            new io.casehub.engine.common.internal.event.CaseStatusChanged(
                caseInstance, oldStatus, io.casehub.api.model.CaseStatus.FAULTED.name()));
      } catch (Exception e) {
        LOG.warnf(
            e,
            "Failed to dispatch CaseStatusChanged for faulted caseId=%s",
            caseInstance.getUuid());
      }
    }
  }

  private void runMutationHandler(
      io.casehub.engine.common.internal.event.CaseMutation mutation,
      io.casehub.engine.common.internal.model.CaseInstance caseInstance) {
    switch (mutation) {
      case io.casehub.engine.common.internal.event.CaseMutation.Evaluation e ->
          e.evaluator().accept(caseInstance);
      case io.casehub.engine.common.internal.event.CaseMutation.Completion c ->
          c.handler().accept(caseInstance);
      case io.casehub.engine.common.internal.event.CaseMutation.StatusChange s ->
          s.handler().accept(caseInstance);
      case io.casehub.engine.common.internal.event.CaseMutation.Timeout t ->
          t.handler().accept(caseInstance);
      case io.casehub.engine.common.internal.event.CaseMutation.SignalApply s ->
          s.handler().accept(caseInstance);
      case io.casehub.engine.common.internal.event.CaseMutation.GateResolution g ->
          g.handler().accept(caseInstance);
    }
  }

  private io.casehub.engine.common.internal.event.MutationResult buildSuccessResult(
      io.casehub.engine.common.internal.event.CaseMutation mutation) {
    return switch (mutation) {
      case io.casehub.engine.common.internal.event.CaseMutation.Evaluation e ->
          new io.casehub.engine.common.internal.event.MutationResult.EvaluationResult(Set.of());
      case io.casehub.engine.common.internal.event.CaseMutation.Completion c ->
          new io.casehub.engine.common.internal.event.MutationResult.CompletionResult(
              true, c.attemptId());
      case io.casehub.engine.common.internal.event.CaseMutation.StatusChange s ->
          new io.casehub.engine.common.internal.event.MutationResult.StatusChangeResult(
              true, s.expectedOldStatus());
      case io.casehub.engine.common.internal.event.CaseMutation.Timeout t ->
          new io.casehub.engine.common.internal.event.MutationResult.TimeoutResult(true);
      case io.casehub.engine.common.internal.event.CaseMutation.SignalApply s ->
          new io.casehub.engine.common.internal.event.MutationResult.SignalResult(true);
      case io.casehub.engine.common.internal.event.CaseMutation.GateResolution g ->
          new io.casehub.engine.common.internal.event.MutationResult.GateResult(true);
    };
  }

  private void drainPendingMutations(UUID caseId, CaseGate gate) {
    while (true) {
      io.casehub.engine.common.internal.event.CaseMutation next;
      Runnable legacyNext;
      lifecycleLock.lock();
      try {
        next = gate.pendingMutations.pollFirst();
        if (next == null) {
          legacyNext = gate.pendingEvaluators.pollFirst();
        } else {
          legacyNext = null;
        }

        if (next == null && legacyNext == null) {
          gate.evaluating = false;
          if (gate.evictWhenDrained) {
            gates.remove(caseId, gate);
            if (loader != null) {
              loader.evict(caseId);
            }
          }
          if (quiescenceTracker != null) {
            try {
              quiescenceTracker.onEvaluationDrained(caseId);
            } catch (Exception e) {
              LOG.warnf(e, "Failed to report drained evaluation for caseId=%s", caseId);
            }
          }
          activeEvaluations--;
          if (activeEvaluations == 0) {
            evaluationsDrained.signalAll();
          }
          return;
        }
      } finally {
        lifecycleLock.unlock();
      }

      if (next != null) {
        executeMutation(gate, next);
      } else {
        runEvaluator(caseId, legacyNext, true);
      }
    }
  }

  private Set<UUID> drainPending(UUID caseId, CaseGate gate) {
    Set<UUID> accumulated = new HashSet<>();
    while (true) {
      Runnable next;
      io.casehub.engine.common.internal.event.CaseMutation mutationNext;
      lifecycleLock.lock();
      try {
        next = gate.pendingEvaluators.pollFirst();
        if (next == null) {
          mutationNext = gate.pendingMutations.pollFirst();
        } else {
          mutationNext = null;
        }
        accumulated.addAll(gate.pendingSignalIds);
        gate.pendingSignalIds.clear();
        if (next == null && mutationNext == null) {
          gate.evaluating = false;
          if (gate.evictWhenDrained) {
            gates.remove(caseId, gate);
            if (loader != null) {
              loader.evict(caseId);
            }
          }
          if (quiescenceTracker != null) {
            try {
              quiescenceTracker.onEvaluationDrained(caseId);
            } catch (Exception e) {
              LOG.warnf(e, "Failed to report drained evaluation for caseId=%s", caseId);
            }
          }
          activeEvaluations--;
          if (activeEvaluations == 0) {
            evaluationsDrained.signalAll();
          }
          return accumulated;
        }
      } finally {
        lifecycleLock.unlock();
      }
      if (next != null) {
        runEvaluator(caseId, next, true);
      } else {
        executeMutation(gate, mutationNext);
      }
    }
  }

  private void runEvaluator(UUID caseId, Runnable evaluator, boolean queued) {
    try {
      evaluator.run();
    } catch (Exception e) {
      LOG.errorf(e, "%s evaluation failed for caseId=%s", queued ? "Queued" : "Initial", caseId);
    }
  }

  private static final class CaseGate {
    final UUID caseId;
    final Deque<Runnable> pendingEvaluators = new ArrayDeque<>();
    final Deque<io.casehub.engine.common.internal.event.CaseMutation> pendingMutations =
        new ArrayDeque<>();
    final Set<UUID> pendingSignalIds = new HashSet<>();
    final java.util.Map<String, UUID> currentAttempts = new java.util.HashMap<>();
    io.casehub.api.model.CaseStatus lastKnownStatus;
    boolean evaluating;
    boolean evictWhenDrained;

    CaseGate(UUID caseId) {
      this.caseId = caseId;
    }
  }
}
