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
package io.casehub.engine.persistence.datastore;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CaseInstanceMapperTest {

  @Test
  void roundTrip_preservesAllFields() {
    CaseInstance original = createTestInstance();

    ObjectNode record = CaseInstanceMapper.toRecord(original);
    CaseInstance restored = CaseInstanceMapper.fromRecord(record);

    assertThat(restored.getUuid()).isEqualTo(original.getUuid());
    assertThat(restored.getState()).isEqualTo(original.getState());
    assertThat(restored.getActorId()).isEqualTo(original.getActorId());
    assertThat(restored.getCreatedAt()).isEqualTo(original.getCreatedAt());
    assertThat(restored.getCaseMetaModel().getNamespace())
        .isEqualTo(original.getCaseMetaModel().getNamespace());
    assertThat(restored.getCaseMetaModel().getName())
        .isEqualTo(original.getCaseMetaModel().getName());
    assertThat(restored.getCaseMetaModel().getVersion())
        .isEqualTo(original.getCaseMetaModel().getVersion());
    assertThat(restored.getLabels()).isEqualTo(original.getLabels());
    assertThat(restored.getTypes()).isEqualTo(original.getTypes());
  }

  @Test
  void roundTrip_nullActorId() {
    CaseInstance original = createTestInstance();
    original.setActorId(null);

    ObjectNode record = CaseInstanceMapper.toRecord(original);
    CaseInstance restored = CaseInstanceMapper.fromRecord(record);

    assertThat(restored.getActorId()).isNull();
  }

  @Test
  void roundTrip_emptyLabelsAndTypes() {
    CaseInstance original = createTestInstance();
    original.getLabels().clear();
    original.getTypes().clear();

    ObjectNode record = CaseInstanceMapper.toRecord(original);
    CaseInstance restored = CaseInstanceMapper.fromRecord(record);

    assertThat(restored.getLabels()).isEmpty();
    assertThat(restored.getTypes()).isEmpty();
  }

  @Test
  void toRecord_includesQueryableFields() {
    CaseInstance instance = createTestInstance();
    ObjectNode record = CaseInstanceMapper.toRecord(instance);

    assertThat(record.get("uuid").asText()).isEqualTo(instance.getUuid().toString());
    assertThat(record.get("state").asText()).isEqualTo("RUNNING");
    assertThat(record.get("namespace").asText()).isEqualTo("test-ns");
    assertThat(record.get("name").asText()).isEqualTo("test-case");
  }

  @Test
  void roundTrip_parentReferences() {
    CaseInstance original = createTestInstance();
    UUID parentId = UUID.randomUUID();
    UUID planItemId = UUID.randomUUID();
    original.setParentCaseId(parentId);
    original.setParentPlanItemId(planItemId);
    original.setWaitingForWorkId("work-123");

    ObjectNode record = CaseInstanceMapper.toRecord(original);
    CaseInstance restored = CaseInstanceMapper.fromRecord(record);

    assertThat(restored.getParentCaseId()).isEqualTo(parentId);
    assertThat(restored.getParentPlanItemId()).isEqualTo(planItemId);
    assertThat(restored.getWaitingForWorkId()).isEqualTo("work-123");
  }

  @Test
  void toRecord_includesTenancyId() {
    CaseInstance instance = createTestInstance();
    instance.tenancyId = "tenant-x";
    ObjectNode record = CaseInstanceMapper.toRecord(instance);
    assertThat(record.get("tenancyId").asText()).isEqualTo("tenant-x");
  }

  @Test
  void toRecord_includesId() {
    CaseInstance instance = createTestInstance();
    instance.id = 42L;
    ObjectNode record = CaseInstanceMapper.toRecord(instance);
    assertThat(record.get("id").asLong()).isEqualTo(42L);
  }

  @Test
  void toRecord_includesPendingActionGate() {
    CaseInstance instance = createTestInstance();
    instance.setPendingActionGate(
        new io.casehub.engine.common.internal.model.PendingActionGate(
            1L,
            "worker-1",
            "idem-1",
            java.util.Map.of(),
            io.casehub.worker.api.PlannedAction.of("act", "ACT"),
            null,
            null,
            null));
    ObjectNode record = CaseInstanceMapper.toRecord(instance);
    assertThat(record.has("pendingActionGate")).isTrue();
    assertThat(record.get("pendingActionGate").asText()).contains("worker-1");
  }

  @Test
  void toRecord_includesPropagationContext() {
    CaseInstance instance = createTestInstance();
    instance.setRawPropagationContextJson("{\"deadline\":\"2026-01-01T00:00:00Z\"}");
    ObjectNode record = CaseInstanceMapper.toRecord(instance);
    assertThat(record.get("propagationContext").asText()).contains("deadline");
  }

  @Test
  void toRecord_includesReachedGoalNames() {
    CaseInstance instance = createTestInstance();
    instance.addReachedGoalName("goal-a");
    instance.addReachedGoalName("goal-b");
    ObjectNode record = CaseInstanceMapper.toRecord(instance);
    assertThat(record.has("reachedGoalNames")).isTrue();
    assertThat(record.get("reachedGoalNames")).hasSize(2);
  }

  @Test
  void toRecord_includesFullCaseMetaModel() {
    CaseInstance instance = createTestInstance();
    CaseMetaModel meta = instance.getCaseMetaModel();
    meta.setDsl("yaml");
    meta.setDefinition(
        new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("key", "val"));
    meta.setCreatedAt(Instant.parse("2026-06-01T00:00:00Z"));
    meta.tenancyId = "meta-tenant";
    ObjectNode record = CaseInstanceMapper.toRecord(instance);
    assertThat(record.get("metaDsl").asText()).isEqualTo("yaml");
    assertThat(record.get("metaDefinition").get("key").asText()).isEqualTo("val");
    assertThat(record.get("metaCreatedAt").asText()).isEqualTo("2026-06-01T00:00:00Z");
    assertThat(record.get("metaTenancyId").asText()).isEqualTo("meta-tenant");
  }

  @Test
  void toRecord_excludesVersion() {
    CaseInstance instance = createTestInstance();
    instance.setVersion(5);
    ObjectNode record = CaseInstanceMapper.toRecord(instance);
    assertThat(record.has("version")).isFalse();
  }

  @Test
  void fromRecord_restoresNewFields() {
    CaseInstance original = createTestInstance();
    original.id = 99L;
    original.tenancyId = "tenant-z";
    original.setPendingActionGate(
        new io.casehub.engine.common.internal.model.PendingActionGate(
            2L,
            "w2",
            "idem-2",
            java.util.Map.of(),
            io.casehub.worker.api.PlannedAction.of("x", "X"),
            null,
            null,
            null));
    original.setRawPropagationContextJson("{\"budget\":100}");
    original.addReachedGoalName("g1");
    CaseMetaModel meta = original.getCaseMetaModel();
    meta.setDsl("yaml");
    meta.setCreatedAt(Instant.parse("2026-06-01T00:00:00Z"));
    meta.tenancyId = "meta-t";

    ObjectNode record = CaseInstanceMapper.toRecord(original);
    CaseInstance restored = CaseInstanceMapper.fromRecord(record);

    assertThat(restored.id).isEqualTo(99L);
    assertThat(restored.tenancyId).isEqualTo("tenant-z");
    assertThat(restored.getPendingActionGate()).isNotNull();
    assertThat(restored.getPendingActionGate().workerId()).isEqualTo("w2");
    assertThat(restored.getRawPropagationContextJson()).contains("budget");
    assertThat(restored.getReachedGoalNames()).contains("g1");
    assertThat(restored.getCaseMetaModel().getDsl()).isEqualTo("yaml");
    assertThat(restored.getCaseMetaModel().getCreatedAt())
        .isEqualTo(Instant.parse("2026-06-01T00:00:00Z"));
    assertThat(restored.getCaseMetaModel().tenancyId).isEqualTo("meta-t");
  }

  @Test
  void fromRecord_readsVersionFromSystemField() {
    CaseInstance original = createTestInstance();
    ObjectNode record = CaseInstanceMapper.toRecord(original);
    record.put("_version", 7);
    CaseInstance restored = CaseInstanceMapper.fromRecord(record);
    assertThat(restored.getVersion()).isEqualTo(7L);
  }

  private CaseInstance createTestInstance() {
    CaseMetaModel meta = new CaseMetaModel();
    meta.setNamespace("test-ns");
    meta.setName("test-case");
    meta.setVersion("1.0");

    CaseInstance instance = new CaseInstance();
    instance.setCaseMetaModel(meta);
    instance.setUuid(UUID.randomUUID());
    instance.setState(CaseStatus.RUNNING);
    instance.setActorId("actor-1");
    instance.setCreatedAt(Instant.now());
    instance.getLabels().addAll(Set.of("urgent", "customer"));
    instance.getTypes().addAll(Set.of("helpdesk", "ticket"));
    return instance;
  }
}
