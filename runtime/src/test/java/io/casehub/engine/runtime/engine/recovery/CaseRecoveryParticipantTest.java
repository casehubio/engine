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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.engine.common.internal.event.CaseMutation;
import io.casehub.engine.common.internal.event.MutationResult;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseMutationSubmitter;
import io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.runtime.engine.loader.CaseInstanceLoader;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CaseRecoveryParticipantTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private CrossTenantCaseInstanceRepository caseRepository;
  private CaseInstanceLoader loader;
  private EventLogRepository eventLogRepository;
  private CaseMutationSubmitter submitter;
  private CaseRecoveryParticipant participant;

  @BeforeEach
  void setUp() {
    caseRepository = mock(CrossTenantCaseInstanceRepository.class);
    loader = mock(CaseInstanceLoader.class);
    eventLogRepository = mock(EventLogRepository.class);
    submitter = mock(CaseMutationSubmitter.class);
    when(submitter.submit(any())).thenReturn(new MutationResult.EvaluationResult(Set.of()));

    participant =
        new CaseRecoveryParticipant(caseRepository, loader, eventLogRepository, submitter);
  }

  @Test
  void priority_is_50() {
    assertEquals(50, participant.priority());
  }

  @Test
  void recover_kicks_evaluation_for_non_terminal_case() {
    CaseInstance ci = buildCase(UUID.randomUUID(), CaseStatus.RUNNING);
    when(caseRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(loader.load(ci.getUuid(), ci.tenancyId)).thenReturn(ci);
    when(eventLogRepository.findByCaseAndTypes(any(), any(), any())).thenReturn(List.of());

    participant.recover();

    ArgumentCaptor<CaseMutation> captor = ArgumentCaptor.forClass(CaseMutation.class);
    verify(submitter).submit(captor.capture());
    assertInstanceOf(CaseMutation.Evaluation.class, captor.getValue());
    assertEquals(ci.getUuid(), captor.getValue().caseId());
  }

  @Test
  void recover_reconstructs_attempt_map_from_event_log() {
    CaseInstance ci = buildCase(UUID.randomUUID(), CaseStatus.RUNNING);
    when(caseRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(loader.load(ci.getUuid(), ci.tenancyId)).thenReturn(ci);

    UUID attemptId = UUID.randomUUID();
    EventLog scheduledEvent = new EventLog();
    scheduledEvent.setCaseId(ci.getUuid());
    scheduledEvent.setEventType(CaseHubEventType.WORKER_SCHEDULED);
    scheduledEvent.setTimestamp(Instant.now());
    ObjectNode metadata = MAPPER.createObjectNode();
    metadata.put("attemptId", attemptId.toString());
    metadata.put("bindingName", "worker-binding");
    scheduledEvent.setMetadata(metadata);

    when(eventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any(), eq(ci.tenancyId)))
        .thenReturn(List.of(scheduledEvent));

    participant.recover();

    verify(submitter).registerAttempt(ci.getUuid(), "worker-binding", attemptId);
    verify(submitter).submit(any());
  }

  @Test
  void recover_skips_cases_not_found_during_reload() {
    CaseInstance ci = buildCase(UUID.randomUUID(), CaseStatus.RUNNING);
    when(caseRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
    when(loader.load(ci.getUuid(), ci.tenancyId)).thenReturn(null);

    participant.recover();

    verify(submitter, never()).submit(any());
  }

  @Test
  void recover_continues_on_individual_case_failure() {
    CaseInstance ci1 = buildCase(UUID.randomUUID(), CaseStatus.RUNNING);
    CaseInstance ci2 = buildCase(UUID.randomUUID(), CaseStatus.RUNNING);
    when(caseRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci1, ci2));
    when(loader.load(ci1.getUuid(), ci1.tenancyId)).thenThrow(new RuntimeException("boom"));
    when(loader.load(ci2.getUuid(), ci2.tenancyId)).thenReturn(ci2);
    when(eventLogRepository.findByCaseAndTypes(any(), any(), any())).thenReturn(List.of());

    participant.recover();

    verify(submitter).submit(any());
  }

  @Test
  void recover_does_nothing_when_no_non_terminal_cases() {
    when(caseRepository.findNonTerminal(anyInt())).thenReturn(List.of());

    participant.recover();

    verify(submitter, never()).submit(any());
    verify(loader, never()).load(any(), any());
  }

  private CaseInstance buildCase(UUID caseId, CaseStatus status) {
    CaseInstance ci = new CaseInstance();
    ci.setUuid(caseId);
    ci.setState(status);
    ci.tenancyId = "test-tenant";
    return ci;
  }
}
