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

import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.model.CaseInstance;
import java.util.UUID;
import java.util.function.Consumer;

public sealed interface CaseMutation {
  UUID caseId();

  String tenancyId();

  record Evaluation(UUID caseId, String tenancyId, Consumer<CaseInstance> evaluator, UUID signalId)
      implements CaseMutation {}

  record Completion(
      UUID caseId,
      String tenancyId,
      UUID attemptId,
      String bindingName,
      Consumer<CaseInstance> handler)
      implements CaseMutation {}

  record StatusChange(
      UUID caseId,
      String tenancyId,
      CaseStatus expectedOldStatus,
      CaseStatus newStatus,
      String reason,
      Consumer<CaseInstance> handler)
      implements CaseMutation {}

  record Timeout(
      UUID caseId,
      String tenancyId,
      UUID attemptId,
      String bindingName,
      Consumer<CaseInstance> handler)
      implements CaseMutation {}

  record SignalApply(UUID caseId, String tenancyId, UUID signalId, Consumer<CaseInstance> handler)
      implements CaseMutation {}

  record GateResolution(UUID caseId, String tenancyId, Consumer<CaseInstance> handler)
      implements CaseMutation {}
}
