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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.api.model.Binding;
import io.casehub.api.model.CaseDefinition;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.SideEffectClassification;
import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.engine.common.internal.event.CaseMutation;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import io.casehub.engine.common.internal.model.CaseNotFoundException;
import io.casehub.engine.common.spi.CaseDefinitionRegistry;
import io.casehub.engine.common.spi.CaseMutationSubmitter;
import io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository;
import io.casehub.engine.common.spi.CrossTenantEventLogRepository;
import io.casehub.engine.common.spi.scheduler.WorkerExecutionManager;
import io.casehub.engine.runtime.engine.loader.CaseInstanceLoader;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DefaultWorkerExecutionRecoveryServiceTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private DefaultWorkerExecutionRecoveryService service;
  private CaseInstanceLoader loader;
  private CrossTenantEventLogRepository eventLogRepository;
  private WorkerExecutionManager executionManager;
  private CrossTenantCaseInstanceRepository crossTenantRepository;
  private CaseDefinitionRegistry definitionRegistry;
  private CaseMutationSubmitter submitter;

  @BeforeEach
  void setUp() {
    loader = mock(CaseInstanceLoader.class);
    eventLogRepository = mock(CrossTenantEventLogRepository.class);
    executionManager = mock(WorkerExecutionManager.class);
    crossTenantRepository = mock(CrossTenantCaseInstanceRepository.class);
    definitionRegistry = mock(CaseDefinitionRegistry.class);
    submitter = mock(CaseMutationSubmitter.class);

    service = new DefaultWorkerExecutionRecoveryService();
    service.caseInstanceLoader = loader;
    service.eventLogRepository = eventLogRepository;
    service.workflowExecutionManager = executionManager;
    service.crossTenantRepository = crossTenantRepository;
    service.definitionRegistry = definitionRegistry;
    service.submitter = submitter;
    service.unknownSideEffectPolicy = "fault";
  }

  @Test
  void loadOrRestoreCaseInstance_delegatesToLoader() {
    UUID caseId = UUID.randomUUID();
    CaseInstance instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setState(CaseStatus.RUNNING);
    when(loader.require(caseId, null)).thenReturn(instance);

    CaseInstance result = service.loadOrRestoreCaseInstance(caseId);

    assertNotNull(result);
    assertEquals(caseId, result.getUuid());
    verify(loader).require(caseId, null);
  }

  @Test
  void loadOrRestoreCaseInstance_throwsWhenNotFound() {
    UUID caseId = UUID.randomUUID();
    when(loader.require(caseId, null)).thenThrow(new CaseNotFoundException(caseId));

    assertThrows(CaseNotFoundException.class, () -> service.loadOrRestoreCaseInstance(caseId));
  }

  @Test
  void recoverPendingScheduledWorkers_queries_per_case() {
    CaseInstance ci = buildRunningCase();
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any())).thenReturn(List.of());

    service.recoverPendingScheduledWorkers();

    verify(crossTenantRepository).findNonTerminal(anyInt());
    verify(eventLogRepository).findByCaseAndTypes(eq(ci.getUuid()), any());
  }

  @Test
  void scheduled_without_any_later_event_is_rescheduled() {
    CaseInstance ci = buildRunningCase();
    EventLog scheduled = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_SCHEDULED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
        .thenReturn(List.of(scheduled));

    service.recoverPendingScheduledWorkers();

    verify(executionManager).schedulePersistedEvent(scheduled);
  }

  @Test
  void completed_worker_is_not_rescheduled() {
    CaseInstance ci = buildRunningCase();
    EventLog scheduled = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_SCHEDULED);
    EventLog completed =
        buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_EXECUTION_COMPLETED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
        .thenReturn(List.of(scheduled, completed));

    service.recoverPendingScheduledWorkers();

    verify(executionManager, never()).schedulePersistedEvent(any());
  }

  @Test
  void failed_worker_is_not_rescheduled() {
    CaseInstance ci = buildRunningCase();
    EventLog scheduled = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_SCHEDULED);
    EventLog failed = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_EXECUTION_FAILED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
        .thenReturn(List.of(scheduled, failed));

    service.recoverPendingScheduledWorkers();

    verify(executionManager, never()).schedulePersistedEvent(any());
  }

  @Test
  void started_without_outcome_idempotent_is_rescheduled() {
    CaseInstance ci = buildRunningCaseWithMeta();
    EventLog scheduled = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_SCHEDULED);
    EventLog started = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_EXECUTION_STARTED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
        .thenReturn(List.of(scheduled, started));
    mockBindingClassification("w1", SideEffectClassification.IDEMPOTENT);

    service.recoverPendingScheduledWorkers();

    verify(executionManager).schedulePersistedEvent(scheduled);
    verify(submitter, never()).submit(any());
  }

  @Test
  void started_without_outcome_non_idempotent_faults_case() {
    CaseInstance ci = buildRunningCaseWithMeta();
    EventLog scheduled = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_SCHEDULED);
    EventLog started = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_EXECUTION_STARTED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
        .thenReturn(List.of(scheduled, started));
    mockBindingClassification("w1", SideEffectClassification.NON_IDEMPOTENT);

    service.recoverPendingScheduledWorkers();

    verify(executionManager, never()).schedulePersistedEvent(any());
    verify(submitter)
        .submit(
            argThat(
                m ->
                    m instanceof CaseMutation.StatusChange sc
                        && sc.newStatus() == CaseStatus.FAULTED));
  }

  @Test
  void started_without_outcome_unknown_with_fault_policy_faults() {
    CaseInstance ci = buildRunningCaseWithMeta();
    EventLog scheduled = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_SCHEDULED);
    EventLog started = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_EXECUTION_STARTED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
        .thenReturn(List.of(scheduled, started));
    mockBindingClassification("w1", SideEffectClassification.UNKNOWN);
    service.unknownSideEffectPolicy = "fault";

    service.recoverPendingScheduledWorkers();

    verify(executionManager, never()).schedulePersistedEvent(any());
    verify(submitter).submit(any());
  }

  @Test
  void started_without_outcome_unknown_with_reschedule_policy_reschedules() {
    CaseInstance ci = buildRunningCaseWithMeta();
    EventLog scheduled = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_SCHEDULED);
    EventLog started = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_EXECUTION_STARTED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
        .thenReturn(List.of(scheduled, started));
    mockBindingClassification("w1", SideEffectClassification.UNKNOWN);
    service.unknownSideEffectPolicy = "reschedule";

    service.recoverPendingScheduledWorkers();

    verify(executionManager).schedulePersistedEvent(scheduled);
    verify(submitter, never()).submit(any());
  }

  @Test
  void waiting_case_workers_are_recovered() {
    CaseInstance ci = buildCase(CaseStatus.WAITING);
    ci.tenancyId = "test-tenant";
    EventLog scheduled = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_SCHEDULED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
        .thenReturn(List.of(scheduled));

    service.recoverPendingScheduledWorkers();

    verify(executionManager).schedulePersistedEvent(scheduled);
  }

  @Test
  void waiting_case_non_idempotent_fault_uses_correct_expected_status() {
    CaseInstance ci = buildCase(CaseStatus.WAITING);
    ci.tenancyId = "test-tenant";
    CaseMetaModel meta = new CaseMetaModel();
    meta.setName("test-case");
    meta.setNamespace("io.casehub.test");
    ci.setCaseMetaModel(meta);
    EventLog scheduled = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_SCHEDULED);
    EventLog started = buildEvent(ci.getUuid(), "w1", CaseHubEventType.WORKER_EXECUTION_STARTED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
        .thenReturn(List.of(scheduled, started));
    mockBindingClassification("w1", SideEffectClassification.NON_IDEMPOTENT);

    service.recoverPendingScheduledWorkers();

    verify(submitter)
        .submit(
            argThat(
                m ->
                    m instanceof CaseMutation.StatusChange sc
                        && sc.newStatus() == CaseStatus.FAULTED
                        && sc.expectedOldStatus() == CaseStatus.WAITING));
  }

  @Test
  void suspended_case_is_skipped() {
    CaseInstance ci = buildCase(CaseStatus.SUSPENDED);
    when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));

    service.recoverPendingScheduledWorkers();

    verify(eventLogRepository, never()).findByCaseAndTypes(any(), any());
  }

  private CaseInstance buildRunningCase() {
    CaseInstance ci = new CaseInstance();
    ci.setUuid(UUID.randomUUID());
    ci.setState(CaseStatus.RUNNING);
    ci.tenancyId = "test-tenant";
    return ci;
  }

  private CaseInstance buildCase(CaseStatus status) {
    CaseInstance ci = new CaseInstance();
    ci.setUuid(UUID.randomUUID());
    ci.setState(status);
    ci.tenancyId = "test-tenant";
    return ci;
  }

  private CaseInstance buildRunningCaseWithMeta() {
    CaseInstance ci = buildRunningCase();
    CaseMetaModel meta = new CaseMetaModel();
    meta.setName("test-case");
    meta.setNamespace("io.casehub.test");
    ci.setCaseMetaModel(meta);
    return ci;
  }

  private EventLog buildEvent(UUID caseId, String workerId, CaseHubEventType type) {
    EventLog e = new EventLog();
    e.setCaseId(caseId);
    e.setWorkerId(workerId);
    e.setEventType(type);
    e.setMetadata(
        MAPPER
            .createObjectNode()
            .put("inputDataHash", "hash-" + workerId)
            .put("bindingName", workerId));
    return e;
  }

  private void mockBindingClassification(
      String bindingName, SideEffectClassification classification) {
    CaseDefinition definition = mock(CaseDefinition.class);
    Binding binding = mock(Binding.class);
    when(binding.getName()).thenReturn(bindingName);
    when(binding.getSideEffectClassification()).thenReturn(classification);
    when(definition.getBindings()).thenReturn(List.of(binding));
    when(definitionRegistry.getCaseDefinition(any())).thenReturn(definition);
  }
}
