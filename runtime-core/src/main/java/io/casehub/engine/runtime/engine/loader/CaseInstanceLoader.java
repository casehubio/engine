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

import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseNotFoundException;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import java.util.UUID;

@jakarta.enterprise.context.ApplicationScoped
public class CaseInstanceLoader implements io.casehub.engine.common.spi.loader.CaseInstanceLoader {

  private static final org.jboss.logging.Logger LOG =
      org.jboss.logging.Logger.getLogger(CaseInstanceLoader.class);
  private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER =
      new com.fasterxml.jackson.databind.ObjectMapper();

  private final CaseInstanceRepository repository;
  private final CaseInstanceCache cache;
  private final io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy recoveryStrategy;
  private final io.casehub.engine.common.spi.EventLogRepository eventLogRepository;
  private final io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository
      crossTenantRepository;

  @jakarta.inject.Inject
  public CaseInstanceLoader(
      CaseInstanceRepository repository,
      CaseInstanceCache cache,
      io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy recoveryStrategy,
      io.casehub.engine.common.spi.EventLogRepository eventLogRepository,
      io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository crossTenantRepository) {
    this.repository = repository;
    this.cache = cache;
    this.recoveryStrategy = recoveryStrategy;
    this.eventLogRepository = eventLogRepository;
    this.crossTenantRepository = crossTenantRepository;
  }

  @Override
  public CaseInstance load(UUID caseId, String tenancyId) {
    CaseInstance cached = cache.get(caseId);
    if (cached != null) {
      return cached;
    }

    CaseInstance instance;
    String resolvedTenancyId;
    if (tenancyId != null) {
      instance = repository.findByUuid(caseId, tenancyId).orElse(null);
      resolvedTenancyId = tenancyId;
    } else {
      instance = crossTenantRepository.findByUuid(caseId).orElse(null);
      resolvedTenancyId = instance != null ? instance.tenancyId : null;
    }
    if (instance == null) {
      return null;
    }

    rehydrate(instance, resolvedTenancyId);
    return cache.computeIfAbsent(caseId, instance);
  }

  @Override
  public CaseInstance require(UUID caseId, String tenancyId) {
    CaseInstance instance = load(caseId, tenancyId);
    if (instance == null) {
      throw new CaseNotFoundException(caseId);
    }
    return instance;
  }

  @Override
  public void evict(UUID caseId) {
    cache.remove(caseId);
  }

  private void rehydrate(CaseInstance instance, String tenancyId) {
    restoreContext(instance);
    restorePropagationContext(instance);
    restoreReachedGoalNames(instance, tenancyId);
  }

  private void restoreContext(CaseInstance instance) {
    instance.setCaseContext(recoveryStrategy.recover(instance));
  }

  private void restorePropagationContext(CaseInstance instance) {
    String json = instance.getRawPropagationContextJson();
    if (json == null || json.isBlank()) {
      return;
    }
    try {
      com.fasterxml.jackson.databind.JsonNode node = MAPPER.readTree(json);
      String traceId = node.get("traceId").asText();
      java.time.Instant deadline = null;
      if (node.has("deadline") && !node.get("deadline").isNull()) {
        deadline = java.time.Instant.parse(node.get("deadline").asText());
      }
      java.time.Duration remainingBudget = null;
      if (node.has("remainingBudget") && !node.get("remainingBudget").isNull()) {
        remainingBudget = java.time.Duration.parse(node.get("remainingBudget").asText());
      }
      java.util.Map<String, String> attributes = new java.util.HashMap<>();
      com.fasterxml.jackson.databind.JsonNode attrsNode = node.get("inheritedAttributes");
      if (attrsNode != null && attrsNode.isObject()) {
        attrsNode.fields().forEachRemaining(e -> attributes.put(e.getKey(), e.getValue().asText()));
      }
      instance.setPropagationContext(
          io.casehub.api.context.PropagationContext.fromStorage(
              traceId, attributes, deadline, remainingBudget));
    } catch (Exception e) {
      LOG.warnf(e, "Failed to deserialize PropagationContext for caseId=%s", instance.getUuid());
    }
  }

  private void restoreReachedGoalNames(CaseInstance instance, String tenancyId) {
    try {
      java.util.List<io.casehub.engine.common.internal.history.EventLog> goalEvents =
          eventLogRepository.findByCaseAndTypes(
              instance.getUuid(),
              java.util.Set.of(io.casehub.api.model.event.CaseHubEventType.GOAL_REACHED),
              tenancyId);
      for (io.casehub.engine.common.internal.history.EventLog event : goalEvents) {
        com.fasterxml.jackson.databind.JsonNode metadata = event.getMetadata();
        if (metadata != null && metadata.has("name")) {
          instance.addReachedGoalName(metadata.get("name").asText());
        }
      }
    } catch (Exception e) {
      LOG.warnf(e, "Failed to restore reachedGoalNames for caseId=%s", instance.getUuid());
    }
  }
}
