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
package io.casehub.engine.runtime.work;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.spi.CrossTenantEventLogRepository;
import io.casehub.engine.common.spi.Resettable;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PendingWorkRegistryResetTest {

  private final CrossTenantEventLogRepository stub =
      new CrossTenantEventLogRepository() {
        @Override
        public List<EventLog> findByTypes(Collection<CaseHubEventType> types) {
          return List.of();
        }

        @Override
        public List<EventLog> findByCaseAndTypes(UUID caseId, Collection<CaseHubEventType> types) {
          return List.of();
        }

        @Override
        public List<String> findSubmittedWorkWithoutCompletion() {
          return List.of();
        }

        @Override
        public List<EventLog> findByWorkerAndTypeAcrossTenants(
            String workerId, CaseHubEventType type) {
          return List.of();
        }

        @Override
        public Optional<EventLog> findById(Long id) {
          return Optional.empty();
        }

        @Override
        public List<EventLog> findByCaseAndWorkerAndType(
            UUID caseId, String workerId, CaseHubEventType type) {
          return List.of();
        }
      };

  @Test
  void implements_resettable() {
    assertThat(new PendingWorkRegistry(stub)).isInstanceOf(Resettable.class);
  }

  @Test
  void reset_clears_pending_futures() {
    var registry = new PendingWorkRegistry(stub);
    registry.register("key-1");
    assertThat(registry.hasPending("key-1")).isTrue();

    ((Resettable) registry).reset();

    assertThat(registry.hasPending("key-1")).isFalse();
  }
}
