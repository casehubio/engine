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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.casehub.api.model.CaseStatus;
import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.event.CaseMutation;
import io.casehub.engine.common.internal.event.MutationResult;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseTerminatedException;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.runtime.engine.loader.CaseInstanceLoader;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CaseMutationSerializerTest {

  private CaseInstanceLoader loader;
  private TerminalCleanupCoordinator cleanupCoordinator;
  private SignalSettlementTracker settlementTracker;
  private EventDispatcher eventDispatcher;
  private CaseInstanceRepository caseInstanceRepository;
  private EventLogRepository eventLogRepository;
  private QuiescenceTracker quiescenceTracker;
  private CaseEvaluationSerializer serializer;

  @BeforeEach
  void setUp() {
    loader = mock(CaseInstanceLoader.class);
    cleanupCoordinator = mock(TerminalCleanupCoordinator.class);
    settlementTracker = mock(SignalSettlementTracker.class);
    eventDispatcher = mock(EventDispatcher.class);
    caseInstanceRepository = mock(CaseInstanceRepository.class);
    eventLogRepository = mock(EventLogRepository.class);
    quiescenceTracker = mock(QuiescenceTracker.class);

    serializer =
        new CaseEvaluationSerializer(
            quiescenceTracker,
            settlementTracker,
            loader,
            cleanupCoordinator,
            eventDispatcher,
            caseInstanceRepository,
            eventLogRepository);
  }

  private CaseInstance runningCase(UUID caseId) {
    CaseInstance ci = new CaseInstance();
    ci.setUuid(caseId);
    ci.setState(CaseStatus.RUNNING);
    ci.tenancyId = "tenant-1";
    when(loader.require(eq(caseId), any())).thenReturn(ci);
    return ci;
  }

  @Test
  void evaluation_loads_case_and_runs_handler() {
    UUID caseId = UUID.randomUUID();
    CaseInstance ci = runningCase(caseId);
    AtomicBoolean ran = new AtomicBoolean(false);

    MutationResult result =
        serializer.submit(
            new CaseMutation.Evaluation(caseId, "tenant-1", instance -> ran.set(true), null));

    assertTrue(ran.get());
    assertInstanceOf(MutationResult.EvaluationResult.class, result);
  }

  @Test
  void completion_with_stale_attemptId_is_rejected() {
    UUID caseId = UUID.randomUUID();
    runningCase(caseId);
    UUID currentAttempt = UUID.randomUUID();
    UUID staleAttempt = UUID.randomUUID();
    serializer.registerAttempt(caseId, "worker1", currentAttempt);

    MutationResult result =
        serializer.submit(
            new CaseMutation.Completion(caseId, "tenant-1", staleAttempt, "worker1", ci -> {}));

    assertInstanceOf(MutationResult.CompletionResult.class, result);
    assertFalse(((MutationResult.CompletionResult) result).accepted());
  }

  @Test
  void completion_with_current_attemptId_is_accepted() {
    UUID caseId = UUID.randomUUID();
    runningCase(caseId);
    UUID currentAttempt = UUID.randomUUID();
    serializer.registerAttempt(caseId, "worker1", currentAttempt);
    AtomicBoolean ran = new AtomicBoolean(false);

    MutationResult result =
        serializer.submit(
            new CaseMutation.Completion(
                caseId, "tenant-1", currentAttempt, "worker1", ci -> ran.set(true)));

    assertTrue(ran.get());
    assertInstanceOf(MutationResult.CompletionResult.class, result);
    assertTrue(((MutationResult.CompletionResult) result).accepted());
  }

  @Test
  void terminal_case_rejects_non_terminal_mutations() {
    UUID caseId = UUID.randomUUID();
    CaseInstance ci = new CaseInstance();
    ci.setUuid(caseId);
    ci.setState(CaseStatus.COMPLETED);
    ci.tenancyId = "tenant-1";
    when(loader.require(eq(caseId), any())).thenReturn(ci);

    serializer.submit(new CaseMutation.Evaluation(caseId, "tenant-1", instance -> {}, null));

    MutationResult result =
        serializer.submit(new CaseMutation.Evaluation(caseId, "tenant-1", instance -> {}, null));

    assertInstanceOf(MutationResult.Rejected.class, result);
    assertTrue(((MutationResult.Rejected) result).reason().contains("terminal"));
  }

  @Test
  void statusChange_cas_rejects_on_mismatch() {
    UUID caseId = UUID.randomUUID();
    runningCase(caseId);

    serializer.submit(new CaseMutation.Evaluation(caseId, "tenant-1", ci -> {}, null));

    MutationResult result =
        serializer.submit(
            new CaseMutation.StatusChange(
                caseId, "tenant-1", CaseStatus.WAITING, CaseStatus.COMPLETED, "done", ci -> {}));

    assertInstanceOf(MutationResult.Rejected.class, result);
    assertTrue(((MutationResult.Rejected) result).reason().contains("mismatch"));
  }

  @Test
  void handler_exception_faults_case() {
    UUID caseId = UUID.randomUUID();
    CaseInstance ci = runningCase(caseId);

    MutationResult result =
        serializer.submit(
            new CaseMutation.Evaluation(
                caseId,
                "tenant-1",
                instance -> {
                  throw new IllegalStateException("handler bug");
                },
                null));

    assertEquals(CaseStatus.FAULTED, ci.getState());
    verify(cleanupCoordinator).cleanup(eq(caseId), eq(ci), eq(CaseStatus.FAULTED));
    verify(eventDispatcher).dispatch(any());
  }

  @Test
  void caseTerminatedException_is_discarded() {
    UUID caseId = UUID.randomUUID();
    CaseInstance ci = runningCase(caseId);

    serializer.submit(
        new CaseMutation.Evaluation(
            caseId,
            "tenant-1",
            instance -> {
              throw new CaseTerminatedException(caseId, CaseStatus.COMPLETED);
            },
            null));

    assertEquals(CaseStatus.RUNNING, ci.getState());
    verify(cleanupCoordinator, never()).cleanup(any(), any(), any());
  }

  @Test
  void concurrent_mutations_for_same_case_return_queued() {
    UUID caseId = UUID.randomUUID();
    runningCase(caseId);

    AtomicBoolean firstStarted = new AtomicBoolean(false);
    AtomicBoolean secondStarted = new AtomicBoolean(false);

    serializer.submit(
        new CaseMutation.Evaluation(
            caseId,
            "tenant-1",
            ci -> {
              firstStarted.set(true);
              MutationResult queued =
                  serializer.submit(
                      new CaseMutation.Evaluation(
                          caseId, "tenant-1", ci2 -> secondStarted.set(true), null));
              assertInstanceOf(MutationResult.Queued.class, queued);
            },
            null));

    assertTrue(firstStarted.get());
    assertTrue(secondStarted.get());
  }

  @Test
  void registerAttempt_allows_matching_completion() {
    UUID caseId = UUID.randomUUID();
    runningCase(caseId);
    UUID attemptId = UUID.randomUUID();

    serializer.registerAttempt(caseId, "worker1", attemptId);

    MutationResult result =
        serializer.submit(
            new CaseMutation.Completion(caseId, "tenant-1", attemptId, "worker1", ci -> {}));

    assertInstanceOf(MutationResult.CompletionResult.class, result);
    assertTrue(((MutationResult.CompletionResult) result).accepted());
  }
}
