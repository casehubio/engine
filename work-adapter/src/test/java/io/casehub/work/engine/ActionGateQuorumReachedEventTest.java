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
package io.casehub.work.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.event.ActionGateApprovedEvent;
import io.casehub.engine.common.internal.event.ActionGateQuorumReachedEvent;
import io.casehub.work.api.GroupStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Refs casehubio/engine#1471. */
class ActionGateQuorumReachedEventTest {

  @Test
  void group_completed_fires_quorum_reached_event() {
    List<Object> dispatched = new ArrayList<>();
    EventDispatcher dispatcher = dispatched::add;
    ActionGateCompletionApplier applier = new ActionGateCompletionApplier(dispatcher);

    UUID caseId = UUID.randomUUID();
    GateRef ref = new GateRef(caseId, 42L);
    applier.applyGroupCompletion(ref, GroupStatus.COMPLETED, "trader-jane", null, "test-tenant");

    assertThat(dispatched).filteredOn(ActionGateQuorumReachedEvent.class::isInstance).hasSize(1);
    ActionGateQuorumReachedEvent event =
        (ActionGateQuorumReachedEvent)
            dispatched.stream()
                .filter(ActionGateQuorumReachedEvent.class::isInstance)
                .findFirst()
                .orElseThrow();
    assertThat(event.caseId()).isEqualTo(caseId);
    assertThat(event.gateId()).isEqualTo(42L);
    assertThat(event.approvedBy()).isEqualTo("trader-jane");
    assertThat(event.tenancyId()).isEqualTo("test-tenant");
  }

  @Test
  void group_completed_still_fires_approved_event() {
    List<Object> dispatched = new ArrayList<>();
    EventDispatcher dispatcher = dispatched::add;
    ActionGateCompletionApplier applier = new ActionGateCompletionApplier(dispatcher);

    UUID caseId = UUID.randomUUID();
    GateRef ref = new GateRef(caseId, 42L);
    applier.applyGroupCompletion(ref, GroupStatus.COMPLETED, "trader-jane", null, "test-tenant");

    assertThat(dispatched).filteredOn(ActionGateApprovedEvent.class::isInstance).hasSize(1);
  }

  @Test
  void group_rejected_does_not_fire_quorum_reached_event() {
    List<Object> dispatched = new ArrayList<>();
    EventDispatcher dispatcher = dispatched::add;
    ActionGateCompletionApplier applier = new ActionGateCompletionApplier(dispatcher);

    UUID caseId = UUID.randomUUID();
    GateRef ref = new GateRef(caseId, 42L);
    applier.applyGroupCompletion(ref, GroupStatus.REJECTED, null, null, "test-tenant");

    assertThat(dispatched).filteredOn(ActionGateQuorumReachedEvent.class::isInstance).isEmpty();
  }
}
