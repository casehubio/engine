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
package io.casehub.engine.common.internal.event;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Published by {@code ActionGateCompletionApplier} when a group gate reaches quorum ({@link
 * io.casehub.work.api.GroupStatus#COMPLETED}). Distinct from {@link ActionGateApprovedEvent} which
 * fires for both individual and group approvals — this event lets downstream observers write
 * quorum-specific audit entries without disambiguation heuristics.
 *
 * @param caseId the case this gate belongs to
 * @param tenancyId the tenant owning the case
 * @param gateId the gate identifier
 * @param approvedBy the last approver who triggered quorum, or null
 * @param resolutionTypeName the resolution type name, or null
 */
public record ActionGateQuorumReachedEvent(
    UUID caseId,
    String tenancyId,
    long gateId,
    @Nullable String approvedBy,
    @Nullable String resolutionTypeName) {}
