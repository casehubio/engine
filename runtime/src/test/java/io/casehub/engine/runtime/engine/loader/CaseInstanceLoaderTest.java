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
package io.casehub.engine.runtime.engine.loader;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseNotFoundException;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CaseInstanceLoaderTest {

  private final CaseInstanceCache cache = mock(CaseInstanceCache.class);
  private final CaseInstanceRepository repo = mock(CaseInstanceRepository.class);
  private final io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy recoveryStrategy =
      mock(io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy.class);
  private final io.casehub.engine.common.spi.EventLogRepository eventLogRepository =
      mock(io.casehub.engine.common.spi.EventLogRepository.class);
  private final io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository crossTenantRepo =
      mock(io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository.class);
  private final CaseInstanceLoader loader =
      new CaseInstanceLoader(repo, cache, recoveryStrategy, eventLogRepository, crossTenantRepo);

  @Test
  void load_returns_cached_instance() {
    UUID caseId = UUID.randomUUID();
    var cached = new CaseInstance();
    cached.setUuid(caseId);
    when(cache.get(caseId)).thenReturn(cached);

    CaseInstance result = loader.load(caseId, "t");

    assertSame(cached, result);
    verify(repo, never()).findByUuid(any(), any());
  }

  @Test
  void load_fetches_from_db_on_cache_miss() {
    UUID caseId = UUID.randomUUID();
    var dbInstance = new CaseInstance();
    dbInstance.setUuid(caseId);
    when(cache.get(caseId)).thenReturn(null);
    when(repo.findByUuid(caseId, "t")).thenReturn(Optional.of(dbInstance));
    when(cache.computeIfAbsent(any(), any())).thenAnswer(inv -> inv.getArgument(1));
    when(eventLogRepository.findByCaseAndTypes(any(), any(), any()))
        .thenReturn(java.util.List.of());

    CaseInstance result = loader.load(caseId, "t");

    assertNotNull(result);
    verify(cache).computeIfAbsent(any(), any());
    verify(recoveryStrategy).recover(any());
  }

  @Test
  void load_returns_null_when_not_found() {
    UUID caseId = UUID.randomUUID();
    when(cache.get(caseId)).thenReturn(null);
    when(repo.findByUuid(caseId, "t")).thenReturn(Optional.empty());

    CaseInstance result = loader.load(caseId, "t");

    assertNull(result);
  }

  @Test
  void require_throws_on_absent_case() {
    UUID caseId = UUID.randomUUID();
    when(cache.get(caseId)).thenReturn(null);
    when(repo.findByUuid(caseId, "t")).thenReturn(Optional.empty());

    assertThrows(CaseNotFoundException.class, () -> loader.require(caseId, "t"));
  }

  @Test
  void evict_removes_from_cache() {
    UUID caseId = UUID.randomUUID();

    loader.evict(caseId);

    verify(cache).remove(caseId);
  }

  @Test
  void rehydrate_restores_propagation_context() {
    UUID caseId = UUID.randomUUID();
    var instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setRawPropagationContextJson(
        "{\"traceId\":\"abc-123\",\"inheritedAttributes\":{\"userId\":\"u1\"},\"deadline\":\"2026-12-14T12:00:00Z\",\"remainingBudget\":\"PT10M\"}");
    when(cache.get(caseId)).thenReturn(null);
    when(repo.findByUuid(caseId, "t")).thenReturn(Optional.of(instance));
    when(cache.computeIfAbsent(any(), any())).thenAnswer(inv -> inv.getArgument(1));
    when(eventLogRepository.findByCaseAndTypes(any(), any(), any()))
        .thenReturn(java.util.List.of());

    CaseInstance result = loader.load(caseId, "t");

    assertNotNull(result.getPropagationContext());
    org.junit.jupiter.api.Assertions.assertEquals(
        "abc-123", result.getPropagationContext().getTraceId());
    org.junit.jupiter.api.Assertions.assertEquals(
        "u1", result.getPropagationContext().getAttribute("userId").orElse(null));
  }

  @Test
  void rehydrate_restores_reached_goal_names() {
    UUID caseId = UUID.randomUUID();
    var instance = new CaseInstance();
    instance.setUuid(caseId);
    when(cache.get(caseId)).thenReturn(null);
    when(repo.findByUuid(caseId, "t")).thenReturn(Optional.of(instance));
    when(cache.computeIfAbsent(any(), any())).thenAnswer(inv -> inv.getArgument(1));

    var goalEvent = new io.casehub.engine.common.internal.history.EventLog();
    goalEvent.setCaseId(caseId);
    goalEvent.setEventType(io.casehub.api.model.event.CaseHubEventType.GOAL_REACHED);
    goalEvent.setMetadata(
        new com.fasterxml.jackson.databind.ObjectMapper()
            .createObjectNode()
            .put("name", "revenue-target"));
    when(eventLogRepository.findByCaseAndTypes(any(), any(), any()))
        .thenReturn(java.util.List.of(goalEvent));

    CaseInstance result = loader.load(caseId, "t");

    org.junit.jupiter.api.Assertions.assertTrue(
        result.getReachedGoalNames().contains("revenue-target"));
  }

  @Test
  void rehydrate_handles_null_propagation_context_json() {
    UUID caseId = UUID.randomUUID();
    var instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setRawPropagationContextJson(null);
    when(cache.get(caseId)).thenReturn(null);
    when(repo.findByUuid(caseId, "t")).thenReturn(Optional.of(instance));
    when(cache.computeIfAbsent(any(), any())).thenAnswer(inv -> inv.getArgument(1));
    when(eventLogRepository.findByCaseAndTypes(any(), any(), any()))
        .thenReturn(java.util.List.of());

    CaseInstance result = loader.load(caseId, "t");

    assertNull(result.getPropagationContext());
  }
}
