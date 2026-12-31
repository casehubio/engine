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
package io.casehub.engine.runtime.engine.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.casehub.api.context.CaseContext;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.context.BridgeResolver;
import io.casehub.engine.common.internal.event.ActionGateApprovedEvent;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.PendingActionGate;
import io.casehub.engine.common.spi.CaseDefinitionRegistry;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import io.casehub.worker.api.PlannedAction;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Refs casehubio/engine#1470. */
class ActionGateApprovedHandlerTest {

  private CaseInstanceCache cache;
  private EventLogRepository eventLogRepository;
  private CaseInstanceRepository caseInstanceRepository;
  private ActionGateApprovedHandler handler;

  @BeforeEach
  void setUp() {
    cache = mock(CaseInstanceCache.class);
    eventLogRepository = mock(EventLogRepository.class);
    caseInstanceRepository = mock(CaseInstanceRepository.class);
    handler =
        new ActionGateApprovedHandler(
            cache,
            mock(CaseDefinitionRegistry.class),
            eventLogRepository,
            mock(EventDispatcher.class),
            mock(BridgeResolver.class),
            caseInstanceRepository);
  }

  private CaseInstance buildInstance(UUID caseId, long gateId) {
    CaseInstance instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setState(CaseStatus.RUNNING);
    instance.tenancyId = "test-tenant";
    instance.setCaseContext(mock(CaseContext.class));
    instance.setPendingActionGate(
        new PendingActionGate(
            gateId,
            "worker-1",
            "idem-1",
            Map.of(),
            PlannedAction.of("do something", "TRADE_EXECUTION"),
            "binding-1",
            "cap-1",
            null));
    return instance;
  }

  @Test
  void eventLog_metadata_includes_approvedBy() {
    UUID caseId = UUID.randomUUID();
    CaseInstance instance = buildInstance(caseId, 42L);
    when(cache.get(caseId)).thenReturn(instance);

    handler.handle(
        new ActionGateApprovedEvent(caseId, "test-tenant", 42L, null, "trader-jane", null, null));

    ArgumentCaptor<EventLog> captor = ArgumentCaptor.forClass(EventLog.class);
    verify(eventLogRepository).append(captor.capture(), eq("test-tenant"));
    EventLog log = captor.getValue();
    assertThat(log.getMetadata()).isNotNull();
    assertThat(log.getMetadata().has("approvedBy")).isTrue();
    assertThat(log.getMetadata().get("approvedBy").asText()).isEqualTo("trader-jane");
  }

  @Test
  void eventLog_metadata_uses_null_node_when_approvedBy_absent() {
    UUID caseId = UUID.randomUUID();
    CaseInstance instance = buildInstance(caseId, 42L);
    when(cache.get(caseId)).thenReturn(instance);

    handler.handle(new ActionGateApprovedEvent(caseId, "test-tenant", 42L, null, null, null, null));

    ArgumentCaptor<EventLog> captor = ArgumentCaptor.forClass(EventLog.class);
    verify(eventLogRepository).append(captor.capture(), eq("test-tenant"));
    EventLog log = captor.getValue();
    assertThat(log.getMetadata()).isNotNull();
    assertThat(log.getMetadata().has("approvedBy")).isTrue();
    assertThat(log.getMetadata().get("approvedBy").isNull()).isTrue();
  }
}
