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

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.event.CaseMutation;
import io.casehub.engine.common.internal.event.MutationResult;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.runtime.engine.loader.CaseInstanceLoader;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class CaseEvaluationSerializerSnapshotTest {

  @Test
  void successful_mutation_persists_context_snapshot() {
    var quiescence = mock(QuiescenceTracker.class);
    var settlement = mock(SignalSettlementTracker.class);
    var loader = mock(CaseInstanceLoader.class);
    var cleanup = mock(TerminalCleanupCoordinator.class);
    var dispatcher = mock(io.casehub.api.spi.event.EventDispatcher.class);
    var repository = mock(CaseInstanceRepository.class);
    var eventLogRepo = mock(EventLogRepository.class);

    var serialiser =
        new CaseEvaluationSerializer(
            quiescence, settlement, loader, cleanup, dispatcher, repository, eventLogRepo);

    UUID caseId = UUID.randomUUID();
    var instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setState(CaseStatus.RUNNING);
    instance.tenancyId = "tenant-1";
    when(loader.require(caseId, "tenant-1")).thenReturn(instance);

    AtomicBoolean handlerCalled = new AtomicBoolean(false);
    var mutation =
        new CaseMutation.Evaluation(caseId, "tenant-1", ci -> handlerCalled.set(true), null);

    serialiser.submit(mutation);

    assertTrue(handlerCalled.get());
    verify(repository).updateContextSnapshot(instance, "tenant-1");
  }

  @Test
  void failed_mutation_does_not_persist_snapshot() {
    var quiescence = mock(QuiescenceTracker.class);
    var settlement = mock(SignalSettlementTracker.class);
    var loader = mock(CaseInstanceLoader.class);
    var cleanup = mock(TerminalCleanupCoordinator.class);
    var dispatcher = mock(io.casehub.api.spi.event.EventDispatcher.class);
    var repository = mock(CaseInstanceRepository.class);
    var eventLogRepo = mock(EventLogRepository.class);

    var serialiser =
        new CaseEvaluationSerializer(
            quiescence, settlement, loader, cleanup, dispatcher, repository, eventLogRepo);

    UUID caseId = UUID.randomUUID();
    var instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setState(CaseStatus.RUNNING);
    instance.tenancyId = "tenant-1";
    when(loader.require(caseId, "tenant-1")).thenReturn(instance);

    var mutation =
        new CaseMutation.Evaluation(
            caseId,
            "tenant-1",
            ci -> {
              throw new RuntimeException("boom");
            },
            null);

    serialiser.submit(mutation);

    verify(repository, never()).updateContextSnapshot(any(), any());
  }

  @Test
  void snapshot_persistence_failure_does_not_fault_case() {
    var quiescence = mock(QuiescenceTracker.class);
    var settlement = mock(SignalSettlementTracker.class);
    var loader = mock(CaseInstanceLoader.class);
    var cleanup = mock(TerminalCleanupCoordinator.class);
    var dispatcher = mock(io.casehub.api.spi.event.EventDispatcher.class);
    var repository = mock(CaseInstanceRepository.class);
    var eventLogRepo = mock(EventLogRepository.class);

    var serialiser =
        new CaseEvaluationSerializer(
            quiescence, settlement, loader, cleanup, dispatcher, repository, eventLogRepo);

    UUID caseId = UUID.randomUUID();
    var instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setState(CaseStatus.RUNNING);
    instance.tenancyId = "tenant-1";
    when(loader.require(caseId, "tenant-1")).thenReturn(instance);
    doThrow(new RuntimeException("DB down")).when(repository).updateContextSnapshot(any(), any());

    AtomicBoolean handlerCalled = new AtomicBoolean(false);
    var mutation =
        new CaseMutation.Evaluation(caseId, "tenant-1", ci -> handlerCalled.set(true), null);

    MutationResult result = serialiser.submit(mutation);

    assertTrue(handlerCalled.get());
    assertInstanceOf(MutationResult.EvaluationResult.class, result);
  }
}
