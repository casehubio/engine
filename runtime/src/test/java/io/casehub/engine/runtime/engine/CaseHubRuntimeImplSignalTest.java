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

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.SignalType;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.loader.CaseInstanceLoader;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Tests for CaseHubRuntimeImpl.signal() and validateTenancy() after migration to
 * CaseInstanceLoader. Refs #1451.
 */
@ExtendWith(MockitoExtension.class)
class CaseHubRuntimeImplSignalTest {

  @Mock CaseHubReactor reactor;
  @Mock io.casehub.engine.common.spi.CaseDefinitionRegistry caseDefinitionRegistry;
  @Mock CaseInstanceLoader caseInstanceLoader;
  @Mock io.casehub.platform.api.routing.StrategyResolver strategyResolver;

  @InjectMocks CaseHubRuntimeImpl runtime;

  @Test
  void typedSignal_loadsInstanceViaLoader() {
    UUID caseId = UUID.randomUUID();
    CaseInstance instance = mock(CaseInstance.class);
    when(instance.getState()).thenReturn(CaseStatus.RUNNING);
    when(instance.getCaseMetaModel()).thenReturn(null);
    when(caseInstanceLoader.load(caseId, null)).thenReturn(instance);

    SignalType<String> signalType = SignalType.of("test-signal", String.class);
    runtime.signal(caseId, signalType, "payload-value");

    verify(caseInstanceLoader).load(caseId, null);
    verify(reactor)
        .signalTyped(
            eq(caseId),
            eq("test-signal"),
            eq("payload-value"),
            eq(String.class),
            eq("java.lang.String"));
  }

  @Test
  void typedSignal_throwsWhenInstanceNotFound() {
    UUID caseId = UUID.randomUUID();
    when(caseInstanceLoader.load(caseId, null)).thenReturn(null);

    SignalType<String> signalType = SignalType.of("test-signal", String.class);
    assertThatThrownBy(() -> runtime.signal(caseId, signalType, "value"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(caseId.toString());
  }

  @Test
  void typedSignal_rejectsTerminalState() {
    UUID caseId = UUID.randomUUID();
    CaseInstance instance = mock(CaseInstance.class);
    when(instance.getState()).thenReturn(CaseStatus.COMPLETED);
    when(caseInstanceLoader.load(caseId, null)).thenReturn(instance);

    SignalType<String> signalType = SignalType.of("test-signal", String.class);
    assertThatThrownBy(() -> runtime.signal(caseId, signalType, "value"))
        .isInstanceOf(io.casehub.api.model.SignalRejectedException.class)
        .hasMessageContaining("terminal");
  }

  @Test
  void validateTenancy_loadsViaLoader() {
    UUID caseId = UUID.randomUUID();
    CaseInstance instance = mock(CaseInstance.class);
    instance.tenancyId = "tenant-A";
    when(caseInstanceLoader.load(caseId, null)).thenReturn(instance);

    runtime.cancelCase(caseId, "tenant-A");

    verify(caseInstanceLoader).load(caseId, null);
    verify(reactor).cancelCase(caseId);
  }

  @Test
  void validateTenancy_throwsWhenInstanceNotFound() {
    UUID caseId = UUID.randomUUID();
    when(caseInstanceLoader.load(caseId, null)).thenReturn(null);

    assertThatThrownBy(() -> runtime.cancelCase(caseId, "tenant-A"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(caseId.toString());
  }

  @Test
  void validateTenancy_throwsOnTenantMismatch() {
    UUID caseId = UUID.randomUUID();
    CaseInstance instance = mock(CaseInstance.class);
    instance.tenancyId = "tenant-B";
    when(caseInstanceLoader.load(caseId, null)).thenReturn(instance);

    assertThatThrownBy(() -> runtime.cancelCase(caseId, "tenant-A"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Tenant mismatch");
  }
}
