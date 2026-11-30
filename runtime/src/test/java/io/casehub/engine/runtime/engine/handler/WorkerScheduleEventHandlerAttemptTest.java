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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.casehub.api.context.CaseContext;
import io.casehub.api.context.ContextLayer;
import io.casehub.api.context.ReadableLayer;
import io.casehub.api.engine.ExpressionEngineRegistry;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.spi.CaseChannelProvider;
import io.casehub.api.spi.WorkerContextProvider;
import io.casehub.api.spi.WorkerExecutionGuard;
import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.context.BridgeResolver;
import io.casehub.engine.common.internal.event.WorkerScheduleEvent;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import io.casehub.engine.common.spi.CaseDefinitionRegistry;
import io.casehub.engine.common.spi.CaseMutationSubmitter;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.common.spi.scheduler.WorkerExecutionManager;
import io.casehub.engine.runtime.engine.QuiescenceTracker;
import io.casehub.engine.runtime.memory.AgentMemoryRetriever;
import io.casehub.worker.api.Capability;
import io.casehub.worker.api.Worker;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class WorkerScheduleEventHandlerAttemptTest {

  @Test
  void handle_registers_attemptId_with_submitter_and_stores_in_eventLog() {
    WorkerExecutionManager executionManager = mock(WorkerExecutionManager.class);
    WorkerExecutionGuard guard = mock(WorkerExecutionGuard.class);
    QuiescenceTracker quiescenceTracker = mock(QuiescenceTracker.class);
    WorkerContextProvider workerContextProvider = mock(WorkerContextProvider.class);
    CaseChannelProvider caseChannelProvider = mock(CaseChannelProvider.class);
    EventDispatcher eventDispatcher = mock(EventDispatcher.class);
    EventLogRepository eventLogRepository = mock(EventLogRepository.class);
    ExpressionEngineRegistry expressionEngineRegistry = mock(ExpressionEngineRegistry.class);
    BridgeResolver bridgeResolver = mock(BridgeResolver.class);
    CaseDefinitionRegistry caseDefinitionRegistry = mock(CaseDefinitionRegistry.class);
    AgentMemoryRetriever agentMemoryRetriever = mock(AgentMemoryRetriever.class);
    CaseMutationSubmitter submitter = mock(CaseMutationSubmitter.class);

    var handler =
        new WorkerScheduleEventHandler(
            executionManager,
            guard,
            quiescenceTracker,
            workerContextProvider,
            caseChannelProvider,
            eventDispatcher,
            eventLogRepository,
            expressionEngineRegistry,
            bridgeResolver,
            caseDefinitionRegistry,
            agentMemoryRetriever,
            Optional.empty(),
            submitter);

    CaseInstance instance = new CaseInstance();
    UUID caseId = UUID.randomUUID();
    instance.setUuid(caseId);
    instance.setState(CaseStatus.RUNNING);
    instance.tenancyId = "tenant-1";
    CaseMetaModel metaModel = mock(CaseMetaModel.class);
    when(metaModel.getName()).thenReturn("test-case");
    instance.setCaseMetaModel(metaModel);

    CaseContext ctx = mock(CaseContext.class);
    ReadableLayer workingLayer = mock(ReadableLayer.class);
    when(workingLayer.asJsonNode())
        .thenReturn(new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode());
    when(ctx.layer(ContextLayer.WORKING)).thenReturn(workingLayer);
    when(ctx.snapshot()).thenReturn(ctx);
    instance.setCaseContext(ctx);

    io.casehub.api.model.CaseDefinition definition =
        mock(io.casehub.api.model.CaseDefinition.class);
    when(caseDefinitionRegistry.getCaseDefinition(any())).thenReturn(definition);

    Worker worker = mock(Worker.class);
    when(worker.name()).thenReturn("test-worker");
    Capability capability = mock(Capability.class);
    when(capability.name()).thenReturn("test-cap");

    io.casehub.api.context.ContextBridge<?> bridge =
        mock(io.casehub.api.context.ContextBridge.class);
    org.mockito.Mockito.doReturn(bridge).when(bridgeResolver).resolve(any(), any());
    org.mockito.Mockito.doReturn(Object.class).when(bridge).contextType();
    when(bridgeResolver.initialise(any(), any(), any())).thenReturn(new Object());
    when(bridgeResolver.serialise(any(), any()))
        .thenReturn(com.fasterxml.jackson.databind.node.NullNode.instance);

    when(eventLogRepository.findSchedulingEvents(any(), any(), any(), any()))
        .thenReturn(Collections.emptyList());
    when(eventLogRepository.appendAndReturnId(any(), any())).thenReturn(42L);

    when(agentMemoryRetriever.retrieve(any(), any(), any(), any(), any()))
        .thenReturn(Collections.emptyList());

    WorkerScheduleEvent event = new WorkerScheduleEvent(instance, worker, capability, "binding-1");

    handler.handle(event);

    ArgumentCaptor<EventLog> eventLogCaptor = ArgumentCaptor.forClass(EventLog.class);
    verify(eventLogRepository).appendAndReturnId(eventLogCaptor.capture(), eq("tenant-1"));
    EventLog captured = eventLogCaptor.getValue();
    assertNotNull(captured.getMetadata().get("attemptId"));
    assertTrue(captured.getMetadata().get("attemptId").asText().length() > 0);

    verify(submitter).registerAttempt(eq(caseId), eq("binding-1"), any(UUID.class));
  }
}
