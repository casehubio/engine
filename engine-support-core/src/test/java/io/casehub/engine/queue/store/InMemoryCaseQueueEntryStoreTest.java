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
package io.casehub.engine.queue.store;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.engine.queue.model.CaseQueueEntry;
import io.casehub.engine.queue.model.QueueEntryStatus;
import io.casehub.engine.queue.spi.CaseQueueEntryStore;
import io.casehub.engine.queue.spi.CaseQueueEntryStoreContractTest;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InMemoryCaseQueueEntryStoreTest extends CaseQueueEntryStoreContractTest {

  private CaseQueueEntryStore store;

  @BeforeEach
  void setUp() {
    store = new InMemoryCaseQueueEntryStore();
  }

  @Override
  protected CaseQueueEntryStore store() {
    return store;
  }

  @Test
  void findById_returnsDetachedCopy() {
    CaseQueueEntry saved = store.save(buildEntry());
    CaseQueueEntry a = store.findById(saved.getId()).orElseThrow();
    CaseQueueEntry b = store.findById(saved.getId()).orElseThrow();
    assertThat(a).isNotSameAs(b);
  }

  @Test
  void mutatingReturnedEntry_doesNotAffectStore() {
    CaseQueueEntry saved = store.save(buildEntry());
    CaseQueueEntry fetched = store.findById(saved.getId()).orElseThrow();
    fetched.setAssignedTo("mutated");
    CaseQueueEntry fresh = store.findById(saved.getId()).orElseThrow();
    assertThat(fresh.getAssignedTo()).isNotEqualTo("mutated");
  }

  private CaseQueueEntry buildEntry() {
    return new CaseQueueEntry(
        UUID.randomUUID(),
        UUID.randomUUID(),
        "tenant-1",
        UUID.randomUUID(),
        "view-1",
        QueueEntryStatus.PENDING,
        Instant.now());
  }
}
