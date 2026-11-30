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
package io.casehub.engine.common.internal.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.model.CaseInstance;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class CaseMutationTest {

  @Test
  void evaluation_carries_caseId_and_tenancyId() {
    UUID caseId = UUID.randomUUID();
    Consumer<CaseInstance> evaluator = ci -> {};
    UUID signalId = UUID.randomUUID();

    var mutation = new CaseMutation.Evaluation(caseId, "tenant-1", evaluator, signalId);

    assertEquals(caseId, mutation.caseId());
    assertEquals("tenant-1", mutation.tenancyId());
    assertEquals(signalId, mutation.signalId());
  }

  @Test
  void statusChange_carries_expectedOldStatus() {
    UUID caseId = UUID.randomUUID();
    Consumer<CaseInstance> handler = ci -> {};

    var mutation =
        new CaseMutation.StatusChange(
            caseId, "tenant-1", CaseStatus.RUNNING, CaseStatus.COMPLETED, "done", handler);

    assertEquals(CaseStatus.RUNNING, mutation.expectedOldStatus());
    assertEquals(CaseStatus.COMPLETED, mutation.newStatus());
    assertEquals("done", mutation.reason());
  }

  @Test
  void completion_carries_attemptId_and_bindingName() {
    UUID caseId = UUID.randomUUID();
    UUID attemptId = UUID.randomUUID();
    Consumer<CaseInstance> handler = ci -> {};

    var mutation = new CaseMutation.Completion(caseId, "tenant-1", attemptId, "workerA", handler);

    assertEquals(attemptId, mutation.attemptId());
    assertEquals("workerA", mutation.bindingName());
  }

  @Test
  void timeout_carries_attemptId_and_bindingName() {
    UUID caseId = UUID.randomUUID();
    UUID attemptId = UUID.randomUUID();
    Consumer<CaseInstance> handler = ci -> {};

    var mutation = new CaseMutation.Timeout(caseId, "tenant-1", attemptId, "workerB", handler);

    assertEquals(attemptId, mutation.attemptId());
    assertEquals("workerB", mutation.bindingName());
  }

  @Test
  void signalApply_carries_signalId() {
    UUID signalId = UUID.randomUUID();
    Consumer<CaseInstance> handler = ci -> {};

    var mutation = new CaseMutation.SignalApply(UUID.randomUUID(), "tenant-1", signalId, handler);

    assertEquals(signalId, mutation.signalId());
  }

  @Test
  void gateResolution_has_caseId_and_tenancyId() {
    UUID caseId = UUID.randomUUID();
    Consumer<CaseInstance> handler = ci -> {};

    var mutation = new CaseMutation.GateResolution(caseId, "tenant-1", handler);

    assertEquals(caseId, mutation.caseId());
    assertEquals("tenant-1", mutation.tenancyId());
  }

  @Test
  void mutationResult_completionResult_reports_acceptance() {
    UUID attemptId = UUID.randomUUID();
    var accepted = new MutationResult.CompletionResult(true, attemptId);
    var rejected = new MutationResult.CompletionResult(false, attemptId);

    assertTrue(accepted.accepted());
    assertFalse(rejected.accepted());
  }

  @Test
  void mutationResult_rejected_carries_reason() {
    var result = new MutationResult.Rejected("case is terminal");
    assertEquals("case is terminal", result.reason());
  }

  @Test
  void mutationResult_queued_carries_caseId() {
    UUID caseId = UUID.randomUUID();
    var result = new MutationResult.Queued(caseId);
    assertEquals(caseId, result.caseId());
  }

  @Test
  void mutationResult_evaluationResult_carries_signalIds() {
    var result = new MutationResult.EvaluationResult(Set.of(UUID.randomUUID()));
    assertEquals(1, result.settledSignalIds().size());
  }

  @Test
  void sealed_interface_permits_exhaustive_switch() {
    CaseMutation mutation = new CaseMutation.Evaluation(UUID.randomUUID(), "t", ci -> {}, null);
    String type =
        switch (mutation) {
          case CaseMutation.Evaluation e -> "eval";
          case CaseMutation.Completion c -> "completion";
          case CaseMutation.StatusChange s -> "status";
          case CaseMutation.Timeout t -> "timeout";
          case CaseMutation.SignalApply s -> "signal";
          case CaseMutation.GateResolution g -> "gate";
        };
    assertEquals("eval", type);
  }
}
