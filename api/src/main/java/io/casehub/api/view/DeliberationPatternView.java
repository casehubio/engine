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
package io.casehub.api.view;

import java.util.List;
import org.jspecify.annotations.Nullable;

public record DeliberationPatternView(
    String category,
    String type,
    @Nullable String name,
    @Nullable String description,
    @Nullable String task,
    @Nullable List<AgentRefView> agents,
    @Nullable FailurePolicyView failurePolicy,
    @Nullable JudgmentView judgment,
    @Nullable Integer maxRounds,
    @Nullable AgentRefView judge,
    @Nullable RoutingView routing,
    @Nullable DecompositionView decomposition,
    @Nullable ActivationView activation,
    @Nullable AggregationView aggregation,
    @Nullable List<TerminationView> termination,
    @Nullable GovernanceView governance)
    implements PatternView {}
