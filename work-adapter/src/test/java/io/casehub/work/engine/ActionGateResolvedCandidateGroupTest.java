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
import io.casehub.work.api.WorkItemRef;
import io.casehub.work.api.WorkItemStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Refs casehubio/engine#1473. */
class ActionGateResolvedCandidateGroupTest {

  @Test
  void approved_event_carries_resolvedCandidateGroup_from_workItem() {
    List<Object> dispatched = new ArrayList<>();
    EventDispatcher dispatcher = dispatched::add;
    ActionGateCompletionApplier applier = new ActionGateCompletionApplier(dispatcher);

    UUID caseId = UUID.randomUUID();
    UUID workItemId = UUID.randomUUID();
    GateRef ref = new GateRef(caseId, 42L);
    WorkItemRef workItemRef =
        new WorkItemRef(
            workItemId,
            WorkItemStatus.COMPLETED,
            ref.encode(),
            "trader-jane",
            null,
            "compliance-team",
            null,
            "test-tenant",
            null,
            null,
            null,
            null);

    applier.apply(ref, WorkItemStatus.COMPLETED, workItemRef, "test-tenant", UUID.randomUUID());

    ActionGateApprovedEvent event =
        (ActionGateApprovedEvent)
            dispatched.stream()
                .filter(ActionGateApprovedEvent.class::isInstance)
                .findFirst()
                .orElseThrow();
    assertThat(event.resolvedCandidateGroup()).isEqualTo("compliance-team");
    assertThat(event.approvedBy()).isEqualTo("trader-jane");
  }

  @Test
  void approved_event_null_candidateGroup_when_not_assigned_from_group() {
    List<Object> dispatched = new ArrayList<>();
    EventDispatcher dispatcher = dispatched::add;
    ActionGateCompletionApplier applier = new ActionGateCompletionApplier(dispatcher);

    UUID caseId = UUID.randomUUID();
    UUID workItemId = UUID.randomUUID();
    GateRef ref = new GateRef(caseId, 42L);
    WorkItemRef workItemRef =
        new WorkItemRef(
            workItemId,
            WorkItemStatus.COMPLETED,
            ref.encode(),
            "trader-jane",
            null,
            null,
            null,
            "test-tenant",
            null,
            null,
            null,
            null);

    applier.apply(ref, WorkItemStatus.COMPLETED, workItemRef, "test-tenant", UUID.randomUUID());

    ActionGateApprovedEvent event =
        (ActionGateApprovedEvent)
            dispatched.stream()
                .filter(ActionGateApprovedEvent.class::isInstance)
                .findFirst()
                .orElseThrow();
    assertThat(event.resolvedCandidateGroup()).isNull();
  }
}
