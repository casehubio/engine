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

import io.casehub.api.model.OnThresholdReached;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SubCaseGroupDeepCopyTest {

  @Test
  void deepCopy_returnsNewInstance() {
    SubCaseGroup original = buildGroup();
    SubCaseGroup copy = original.deepCopy();
    assertThat(copy).isNotSameAs(original);
  }

  @Test
  void deepCopy_copiesAllFields() {
    SubCaseGroup original = buildGroup();
    SubCaseGroup copy = original.deepCopy();

    assertThat(copy.getParentCaseId()).isEqualTo(original.getParentCaseId());
    assertThat(copy.getGroupId()).isEqualTo(original.getGroupId());
    assertThat(copy.getInstanceCount()).isEqualTo(original.getInstanceCount());
    assertThat(copy.getRequiredCount()).isEqualTo(original.getRequiredCount());
    assertThat(copy.getCompletedCount()).isEqualTo(original.getCompletedCount());
    assertThat(copy.getRejectedCount()).isEqualTo(original.getRejectedCount());
    assertThat(copy.isPolicyTriggered()).isEqualTo(original.isPolicyTriggered());
    assertThat(copy.getOnThresholdReached()).isEqualTo(original.getOnThresholdReached());
    assertThat(copy.getChildCaseIds()).isEqualTo(original.getChildCaseIds());
    assertThat(copy.getBindingName()).isEqualTo(original.getBindingName());
  }

  @Test
  void deepCopy_childCaseIdsAreIndependent() {
    SubCaseGroup original = buildGroup();
    SubCaseGroup copy = original.deepCopy();

    copy.addChildCaseId(UUID.randomUUID());
    assertThat(copy.getChildCaseIds()).hasSize(2);
    assertThat(original.getChildCaseIds()).hasSize(1);
  }

  private SubCaseGroup buildGroup() {
    SubCaseGroup g = new SubCaseGroup();
    g.setParentCaseId(UUID.randomUUID());
    g.setGroupId("group-1");
    g.setInstanceCount(3);
    g.setRequiredCount(2);
    g.setCompletedCount(1);
    g.setRejectedCount(0);
    g.setPolicyTriggered(false);
    g.setOnThresholdReached(OnThresholdReached.KEEP);
    g.addChildCaseId(UUID.randomUUID());
    g.setBindingName("binding-1");
    return g;
  }
}
