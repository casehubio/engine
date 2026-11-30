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
package io.casehub.engine.runtime.engine.recovery;

import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.engine.common.internal.event.CaseMutation;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseMutationSubmitter;
import io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.common.spi.StartupRecoveryParticipant;
import io.casehub.engine.runtime.engine.loader.CaseInstanceLoader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jboss.logging.Logger;

public class CaseRecoveryParticipant implements StartupRecoveryParticipant {

  private static final Logger LOG = Logger.getLogger(CaseRecoveryParticipant.class);
  private static final int BATCH_SIZE = 100;

  private final CrossTenantCaseInstanceRepository caseRepository;
  private final CaseInstanceLoader loader;
  private final EventLogRepository eventLogRepository;
  private final CaseMutationSubmitter submitter;

  public CaseRecoveryParticipant(
      CrossTenantCaseInstanceRepository caseRepository,
      CaseInstanceLoader loader,
      EventLogRepository eventLogRepository,
      CaseMutationSubmitter submitter) {
    this.caseRepository = caseRepository;
    this.loader = loader;
    this.eventLogRepository = eventLogRepository;
    this.submitter = submitter;
  }

  @Override
  public int priority() {
    return 50;
  }

  @Override
  public void recover() {
    List<CaseInstance> nonTerminal = caseRepository.findNonTerminal(BATCH_SIZE);
    LOG.infof("Recovery: found %d non-terminal cases to recover", nonTerminal.size());

    int recovered = 0;
    for (CaseInstance ci : nonTerminal) {
      try {
        CaseInstance loaded = loader.load(ci.getUuid(), ci.tenancyId);
        if (loaded == null) {
          LOG.warnf("Recovery: case %s not found during reload — skipping", ci.getUuid());
          continue;
        }

        reconstructAttempts(loaded);

        submitter.submit(
            new CaseMutation.Evaluation(
                loaded.getUuid(), loaded.tenancyId, caseInstance -> {}, null));
        recovered++;
      } catch (Exception e) {
        LOG.warnf(e, "Recovery failed for caseId=%s — continuing", ci.getUuid());
      }
    }
    LOG.infof("Recovery: recovered %d/%d cases", recovered, nonTerminal.size());
  }

  private void reconstructAttempts(CaseInstance ci) {
    List<EventLog> events =
        eventLogRepository.findByCaseAndTypes(
            ci.getUuid(), List.of(CaseHubEventType.WORKER_SCHEDULED), ci.tenancyId);

    Map<String, UUID> latestAttempts = new HashMap<>();
    for (EventLog event : events) {
      if (event.getMetadata() == null) {
        continue;
      }
      var metadata = event.getMetadata();
      if (!metadata.has("attemptId") || !metadata.has("bindingName")) {
        continue;
      }
      String bindingName = metadata.get("bindingName").asText();
      String attemptIdStr = metadata.get("attemptId").asText();
      try {
        latestAttempts.put(bindingName, UUID.fromString(attemptIdStr));
      } catch (IllegalArgumentException e) {
        LOG.warnf(
            "Invalid attemptId '%s' in EventLog for caseId=%s — skipping",
            attemptIdStr, ci.getUuid());
      }
    }

    for (Map.Entry<String, UUID> entry : latestAttempts.entrySet()) {
      submitter.registerAttempt(ci.getUuid(), entry.getKey(), entry.getValue());
    }

    if (!latestAttempts.isEmpty()) {
      LOG.debugf(
          "Recovery: reconstructed %d attempt(s) for caseId=%s",
          latestAttempts.size(), ci.getUuid());
    }
  }
}
