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
package io.casehub.engine.queue.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CaseQueueEntryDeepCopyTest {

  @Test
  void deepCopy_returnsNewInstance() {
    CaseQueueEntry original = buildEntry();
    CaseQueueEntry copy = original.deepCopy();
    assertThat(copy).isNotSameAs(original);
  }

  @Test
  void deepCopy_copiesAllFields() {
    CaseQueueEntry original = buildEntry();
    CaseQueueEntry copy = original.deepCopy();

    assertThat(copy.getId()).isEqualTo(original.getId());
    assertThat(copy.getCaseId()).isEqualTo(original.getCaseId());
    assertThat(copy.getTenancyId()).isEqualTo(original.getTenancyId());
    assertThat(copy.getViewId()).isEqualTo(original.getViewId());
    assertThat(copy.getViewName()).isEqualTo(original.getViewName());
    assertThat(copy.getStatus()).isEqualTo(original.getStatus());
    assertThat(copy.getAssignedTo()).isEqualTo(original.getAssignedTo());
    assertThat(copy.getClaimedAt()).isEqualTo(original.getClaimedAt());
    assertThat(copy.getEscalatedAt()).isEqualTo(original.getEscalatedAt());
    assertThat(copy.getPreviousViewId()).isEqualTo(original.getPreviousViewId());
    assertThat(copy.getPreviousViewName()).isEqualTo(original.getPreviousViewName());
    assertThat(copy.getCreatedAt()).isEqualTo(original.getCreatedAt());
  }

  @Test
  void deepCopy_mutationDoesNotAffectOriginal() {
    CaseQueueEntry original = buildEntry();
    CaseQueueEntry copy = original.deepCopy();
    copy.setAssignedTo("other-user");
    assertThat(original.getAssignedTo()).isEqualTo("user-1");
  }

  private CaseQueueEntry buildEntry() {
    CaseQueueEntry e =
        new CaseQueueEntry(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "tenant-1",
            UUID.randomUUID(),
            "view-1",
            QueueEntryStatus.PENDING,
            Instant.now());
    e.setAssignedTo("user-1");
    e.setClaimedAt(Instant.now());
    e.setEscalatedAt(Instant.now());
    e.setPreviousViewId(UUID.randomUUID());
    e.setPreviousViewName("prev-view");
    return e;
  }
}
