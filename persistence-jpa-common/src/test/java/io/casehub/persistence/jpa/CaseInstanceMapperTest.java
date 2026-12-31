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
package io.casehub.persistence.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.model.CaseInstance;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CaseInstanceMapperTest {

  @Test
  void toModel_restores_all_persisted_fields() {
    var entity = new CaseInstanceEntity();
    entity.id = 42L;
    entity.uuid = UUID.randomUUID();
    entity.tenancyId = "tenant-1";
    entity.state = CaseStatus.RUNNING;
    entity.actorId = "actor-1";
    entity.createdAt = Instant.now();
    entity.parentCaseId = UUID.randomUUID();
    entity.parentPlanItemId = UUID.randomUUID();
    entity.waitingForWorkId = "work-123";
    entity.labels = new LinkedHashSet<>(Set.of("urgent", "priority"));
    entity.types = new LinkedHashSet<>(Set.of("incident"));
    entity.exchangeHeaders = Map.of("key", "value");

    var metaEntity = new CaseMetaModelEntity();
    metaEntity.id = 1L;
    metaEntity.tenancyId = "tenant-1";
    metaEntity.name = "test-case";
    metaEntity.namespace = "ns";
    metaEntity.version = "1.0";
    metaEntity.title = "Test Case";
    entity.caseMetaModel = metaEntity;

    CaseInstance model = CaseInstanceMapper.toModel(entity);

    assertEquals(42L, model.id);
    assertEquals(entity.uuid, model.getUuid());
    assertEquals("tenant-1", model.tenancyId);
    assertEquals(CaseStatus.RUNNING, model.getState());
    assertEquals("actor-1", model.getActorId());
    assertNotNull(model.getCreatedAt());
    assertEquals(entity.parentCaseId, model.getParentCaseId());
    assertEquals(entity.parentPlanItemId, model.getParentPlanItemId());
    assertEquals("work-123", model.getWaitingForWorkId());
    assertEquals(Set.of("urgent", "priority"), model.getLabels());
    assertEquals(Set.of("incident"), model.getTypes());
    assertEquals(Map.of("key", "value"), model.getExchangeHeaders());
    assertNotNull(model.getCaseMetaModel());
    assertEquals("test-case", model.getCaseMetaModel().getName());
    assertEquals("ns", model.getCaseMetaModel().getNamespace());
    assertEquals("1.0", model.getCaseMetaModel().getVersion());
  }

  @Test
  void toModel_handles_null_caseMetaModel() {
    var entity = new CaseInstanceEntity();
    entity.uuid = UUID.randomUUID();
    entity.tenancyId = "t";
    entity.state = CaseStatus.STARTING;
    entity.createdAt = Instant.now();
    entity.labels = new LinkedHashSet<>();
    entity.types = new LinkedHashSet<>();

    CaseInstance model = CaseInstanceMapper.toModel(entity);

    assertNull(model.getCaseMetaModel());
  }

  @Test
  void toModel_handles_null_exchangeHeaders() {
    var entity = new CaseInstanceEntity();
    entity.uuid = UUID.randomUUID();
    entity.tenancyId = "t";
    entity.state = CaseStatus.RUNNING;
    entity.createdAt = Instant.now();
    entity.labels = new LinkedHashSet<>();
    entity.types = new LinkedHashSet<>();
    entity.exchangeHeaders = null;

    CaseInstance model = CaseInstanceMapper.toModel(entity);

    assertNotNull(model.getExchangeHeaders());
  }

  @Test
  void toModel_maps_version() {
    var entity = new CaseInstanceEntity();
    entity.uuid = UUID.randomUUID();
    entity.tenancyId = "t";
    entity.state = CaseStatus.RUNNING;
    entity.createdAt = Instant.now();
    entity.labels = new LinkedHashSet<>();
    entity.types = new LinkedHashSet<>();
    entity.version = 5L;

    CaseInstance model = CaseInstanceMapper.toModel(entity);

    assertEquals(5L, model.getVersion());
  }

  @Test
  void toModel_handles_null_pendingActionGate() {
    var entity = new CaseInstanceEntity();
    entity.uuid = UUID.randomUUID();
    entity.tenancyId = "t";
    entity.state = CaseStatus.RUNNING;
    entity.createdAt = Instant.now();
    entity.labels = new LinkedHashSet<>();
    entity.types = new LinkedHashSet<>();
    entity.pendingActionGate = null;

    CaseInstance model = CaseInstanceMapper.toModel(entity);

    assertNull(model.getPendingActionGate());
  }
}
