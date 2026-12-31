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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.casehub.api.spi.QuorumConfig;
import io.casehub.api.spi.RiskDecision;
import io.casehub.engine.common.spi.ActionGateScheduleRequest;
import io.casehub.work.api.MultiInstanceConfig;
import io.casehub.work.api.WorkItemCreateRequest;
import io.casehub.work.api.spi.WorkItemCreator;
import io.casehub.worker.api.PlannedAction;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Refs casehubio/engine#1472. */
class ActionGateAssignmentStrategyTest {

  @Test
  void per_group_strategy_creates_one_instance_per_candidate_group() {
    WorkItemCreator creator = mock(WorkItemCreator.class);
    ActionGateWorkItemHandler handler = new ActionGateWorkItemHandler(creator);

    QuorumConfig quorum = QuorumConfig.perGroup(2);
    RiskDecision.GateRequired gate =
        new RiskDecision.GateRequired(
            "dual approval", true, null, Duration.ofHours(1), "TRADE", null, quorum);

    ActionGateScheduleRequest request =
        new ActionGateScheduleRequest(
            UUID.randomUUID(),
            "test-tenant",
            42L,
            PlannedAction.of("execute trade", "TRADE_EXECUTION"),
            gate,
            Set.of("risk-officers", "portfolio-managers"),
            null);

    handler.schedule(request);

    ArgumentCaptor<MultiInstanceConfig> configCaptor =
        ArgumentCaptor.forClass(MultiInstanceConfig.class);
    verify(creator).createMultiInstance(any(WorkItemCreateRequest.class), configCaptor.capture());

    MultiInstanceConfig config = configCaptor.getValue();
    assertThat(config.assignmentStrategyName()).isEqualTo("per-group");
    assertThat(config.instanceCount()).isEqualTo(2);
    assertThat(config.requiredCount()).isEqualTo(2);
    assertThat(config.explicitAssignees()).containsExactly("portfolio-managers", "risk-officers");
  }

  @Test
  void pool_strategy_is_default_when_no_strategy_specified() {
    WorkItemCreator creator = mock(WorkItemCreator.class);
    ActionGateWorkItemHandler handler = new ActionGateWorkItemHandler(creator);

    QuorumConfig quorum = QuorumConfig.unanimous(2);
    RiskDecision.GateRequired gate =
        new RiskDecision.GateRequired(
            "dual approval", true, null, Duration.ofHours(1), "TRADE", null, quorum);

    ActionGateScheduleRequest request =
        new ActionGateScheduleRequest(
            UUID.randomUUID(),
            "test-tenant",
            42L,
            PlannedAction.of("execute trade", "TRADE_EXECUTION"),
            gate,
            Set.of("risk-officers", "portfolio-managers"),
            null);

    handler.schedule(request);

    ArgumentCaptor<MultiInstanceConfig> configCaptor =
        ArgumentCaptor.forClass(MultiInstanceConfig.class);
    verify(creator).createMultiInstance(any(WorkItemCreateRequest.class), configCaptor.capture());

    MultiInstanceConfig config = configCaptor.getValue();
    assertThat(config.assignmentStrategyName()).isEqualTo("pool");
    assertThat(config.explicitAssignees()).isNull();
  }
}
