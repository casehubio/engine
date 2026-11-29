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
package io.casehub.engine.common.internal.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.casehub.api.model.CaseStatus;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CaseInstanceDeepCopyTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  void deepCopy_returnsNewInstance() {
    CaseInstance original = buildInstance();
    CaseInstance copy = original.deepCopy();
    assertThat(copy).isNotSameAs(original);
  }

  @Test
  void deepCopy_copiesAllScalarFields() {
    CaseInstance original = buildInstance();
    CaseInstance copy = original.deepCopy();

    assertThat(copy.id).isEqualTo(original.id);
    assertThat(copy.tenancyId).isEqualTo(original.tenancyId);
    assertThat(copy.getUuid()).isEqualTo(original.getUuid());
    assertThat(copy.getVersion()).isEqualTo(original.getVersion());
    assertThat(copy.getState()).isEqualTo(original.getState());
    assertThat(copy.getWaitingForWorkId()).isEqualTo(original.getWaitingForWorkId());
    assertThat(copy.getParentPlanItemId()).isEqualTo(original.getParentPlanItemId());
    assertThat(copy.getParentCaseId()).isEqualTo(original.getParentCaseId());
    assertThat(copy.getActorId()).isEqualTo(original.getActorId());
    assertThat(copy.getCreatedAt()).isEqualTo(original.getCreatedAt());
  }

  @Test
  void deepCopy_contextSnapshotIsIndependent() {
    CaseInstance original = buildInstance();
    CaseInstance copy = original.deepCopy();

    assertThat(copy.getContextSnapshot()).isNotSameAs(original.getContextSnapshot());
    ((ObjectNode) copy.getContextSnapshot()).put("mutated", true);
    assertThat(original.getContextSnapshot().has("mutated")).isFalse();
  }

  @Test
  void deepCopy_labelsAreIndependent() {
    CaseInstance original = buildInstance();
    CaseInstance copy = original.deepCopy();

    assertThat(copy.getLabels()).isNotSameAs(original.getLabels());
    copy.getLabels().add("new-label");
    assertThat(original.getLabels()).doesNotContain("new-label");
  }

  @Test
  void deepCopy_typesAreIndependent() {
    CaseInstance original = buildInstance();
    CaseInstance copy = original.deepCopy();

    assertThat(copy.getTypes()).isNotSameAs(original.getTypes());
    copy.getTypes().add("new-type");
    assertThat(original.getTypes()).doesNotContain("new-type");
  }

  @Test
  void deepCopy_exchangeHeadersAreIndependent() {
    CaseInstance original = buildInstance();
    CaseInstance copy = original.deepCopy();

    assertThat(copy.getExchangeHeaders()).isNotSameAs(original.getExchangeHeaders());
    copy.getExchangeHeaders().put("new-key", "value");
    assertThat(original.getExchangeHeaders()).doesNotContainKey("new-key");
  }

  @Test
  void deepCopy_sharesImmutableReferences() {
    CaseInstance original = buildInstance();
    CaseInstance copy = original.deepCopy();

    assertThat(copy.getCaseContext()).isSameAs(original.getCaseContext());
    assertThat(copy.getPropagationContext()).isSameAs(original.getPropagationContext());
    assertThat(copy.getCaseMetaModel()).isSameAs(original.getCaseMetaModel());
  }

  private CaseInstance buildInstance() {
    CaseInstance ci = new CaseInstance();
    ci.id = 42L;
    ci.tenancyId = "tenant-1";
    ci.setUuid(UUID.randomUUID());
    ci.setVersion(3L);
    ci.setState(CaseStatus.RUNNING);
    ci.setWaitingForWorkId("work-1");
    ci.setParentPlanItemId(UUID.randomUUID());
    ci.setParentCaseId(UUID.randomUUID());
    ci.setActorId("actor-1");
    ci.setCreatedAt(Instant.now());

    ObjectNode snapshot = MAPPER.createObjectNode();
    snapshot.put("key", "value");
    ci.setContextSnapshot(snapshot);

    Set<String> labels = new HashSet<>();
    labels.add("urgent");
    ci.setLabels(labels);

    Set<String> types = new HashSet<>();
    types.add("incident");
    ci.setTypes(types);

    Map<String, Object> headers = new HashMap<>();
    headers.put("source", "test");
    ci.setExchangeHeaders(headers);

    return ci;
  }
}
