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

import io.casehub.api.model.Binding;
import io.casehub.api.model.CaseDefinition;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.SideEffectClassification;
import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.engine.common.internal.event.CaseMutation;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.qualifier.CrossTenant;
import io.casehub.engine.common.spi.CaseDefinitionRegistry;
import io.casehub.engine.common.spi.CaseMutationSubmitter;
import io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository;
import io.casehub.engine.common.spi.CrossTenantEventLogRepository;
import io.casehub.engine.common.spi.recovery.WorkerExecutionRecoveryService;
import io.casehub.engine.common.spi.scheduler.WorkerExecutionManager;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jboss.logging.Logger;

@ApplicationScoped
public class DefaultWorkerExecutionRecoveryService implements WorkerExecutionRecoveryService {

  private static final Logger LOG = Logger.getLogger(DefaultWorkerExecutionRecoveryService.class);
  private static final int BATCH_SIZE = 100;

  private static final EnumSet<CaseHubEventType> RECOVERY_EVENT_TYPES =
      EnumSet.of(
          CaseHubEventType.WORKER_SCHEDULED,
          CaseHubEventType.WORKER_EXECUTION_STARTED,
          CaseHubEventType.WORKER_EXECUTION_COMPLETED,
          CaseHubEventType.WORKER_EXECUTION_FAILED);

  @Inject io.casehub.engine.runtime.engine.loader.CaseInstanceLoader caseInstanceLoader;
  @Inject @CrossTenant CrossTenantEventLogRepository eventLogRepository;
  @Inject WorkerExecutionManager workflowExecutionManager;
  @Inject CrossTenantCaseInstanceRepository crossTenantRepository;
  @Inject CaseDefinitionRegistry definitionRegistry;
  @Inject CaseMutationSubmitter submitter;

  @org.eclipse.microprofile.config.inject.ConfigProperty(
      name = "casehub.engine.recovery.unknown-side-effect-policy",
      defaultValue = "fault")
  String unknownSideEffectPolicy;

  @Override
  public CaseInstance loadOrRestoreCaseInstance(UUID caseId) {
    return caseInstanceLoader.require(caseId, null);
  }

  @Override
  public void recoverPendingScheduledWorkers() {
    List<CaseInstance> nonTerminal = crossTenantRepository.findNonTerminal(BATCH_SIZE);
    LOG.infof("Worker recovery: found %d non-terminal cases", nonTerminal.size());
    int rescheduled = 0;
    int faulted = 0;
    for (CaseInstance ci : nonTerminal) {
      if (!isRecoverable(ci)) continue;
      RecoveryResult result = recoverWorkersForCase(ci);
      rescheduled += result.rescheduled;
      faulted += result.faulted;
    }
    LOG.infof("Worker recovery: rescheduled %d, faulted %d", rescheduled, faulted);
  }

  private boolean isRecoverable(CaseInstance ci) {
    CaseStatus state = ci.getState();
    return state == CaseStatus.RUNNING || state == CaseStatus.WAITING;
  }

  private RecoveryResult recoverWorkersForCase(CaseInstance ci) {
    List<EventLog> events =
        eventLogRepository.findByCaseAndTypes(ci.getUuid(), RECOVERY_EVENT_TYPES);
    Map<String, EventLog> scheduledByKey = new LinkedHashMap<>();
    Set<String> completedKeys = new HashSet<>();
    Set<String> startedOnlyKeys = new HashSet<>();

    for (EventLog event : events) {
      String key = executionKey(event);
      if (key == null) continue;
      switch (event.getEventType()) {
        case WORKER_SCHEDULED -> scheduledByKey.putIfAbsent(key, event);
        case WORKER_EXECUTION_COMPLETED, WORKER_EXECUTION_FAILED -> completedKeys.add(key);
        case WORKER_EXECUTION_STARTED -> startedOnlyKeys.add(key);
        default -> {}
      }
    }

    startedOnlyKeys.removeAll(completedKeys);

    int rescheduledCount = 0;
    int faultedCount = 0;

    for (Map.Entry<String, EventLog> entry : scheduledByKey.entrySet()) {
      String key = entry.getKey();
      EventLog scheduledEvent = entry.getValue();

      if (completedKeys.contains(key)) continue;

      if (startedOnlyKeys.contains(key)) {
        SideEffectClassification classification = lookupClassification(ci, scheduledEvent);
        if (classification == SideEffectClassification.IDEMPOTENT
            || (classification == SideEffectClassification.UNKNOWN
                && "reschedule".equals(unknownSideEffectPolicy))) {
          LOG.infof(
              "Recovery: rescheduling STARTED-without-outcome worker (%s) for caseId=%s key=%s",
              classification, ci.getUuid(), key);
          workflowExecutionManager.schedulePersistedEvent(scheduledEvent);
          rescheduledCount++;
        } else {
          LOG.warnf(
              "Recovery: faulting case %s — STARTED-without-outcome worker with classification=%s key=%s",
              ci.getUuid(), classification, key);
          submitter.submit(
              new CaseMutation.StatusChange(
                  ci.getUuid(),
                  ci.tenancyId,
                  CaseStatus.RUNNING,
                  CaseStatus.FAULTED,
                  "Non-idempotent worker crashed mid-execution (classification="
                      + classification
                      + ")",
                  instance -> {}));
          faultedCount++;
          break;
        }
      } else {
        workflowExecutionManager.schedulePersistedEvent(scheduledEvent);
        rescheduledCount++;
      }
    }

    return new RecoveryResult(rescheduledCount, faultedCount);
  }

  private SideEffectClassification lookupClassification(CaseInstance ci, EventLog scheduledEvent) {
    if (ci.getCaseMetaModel() == null) return SideEffectClassification.UNKNOWN;
    CaseDefinition definition = definitionRegistry.getCaseDefinition(ci.getCaseMetaModel());
    if (definition == null) return SideEffectClassification.UNKNOWN;
    String bindingName = extractBindingName(scheduledEvent);
    if (bindingName == null) return SideEffectClassification.UNKNOWN;
    return definition.getBindings().stream()
        .filter(b -> bindingName.equals(b.getName()))
        .findFirst()
        .map(Binding::getSideEffectClassification)
        .orElse(SideEffectClassification.UNKNOWN);
  }

  private String extractBindingName(EventLog event) {
    com.fasterxml.jackson.databind.JsonNode metadata = event.getMetadata();
    if (metadata == null || !metadata.has("bindingName")) return null;
    return metadata.get("bindingName").asText();
  }

  private String executionKey(EventLog eventLog) {
    com.fasterxml.jackson.databind.JsonNode metadata = eventLog.getMetadata();
    if (metadata == null || eventLog.getCaseId() == null || eventLog.getWorkerId() == null)
      return null;
    com.fasterxml.jackson.databind.JsonNode inputDataHash = metadata.get("inputDataHash");
    if (inputDataHash == null || inputDataHash.isNull()) return null;
    return eventLog.getCaseId() + "|" + eventLog.getWorkerId() + "|" + inputDataHash.asText();
  }

  private record RecoveryResult(int rescheduled, int faulted) {}
}
