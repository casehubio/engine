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
package io.casehub.engine.planning.handler;

import io.casehub.engine.common.internal.event.OutcomeDisposition;
import java.util.Optional;

/**
 * Carries caller context through {@link PlanItemTransitionService#transition} to control which
 * post-transition effects fire. Cascading context suppresses per-child compound eval and
 * CONTEXT_CHANGED dispatch during compound termination cascades. Disposition context controls
 * disposition-dependent effects for FAULTED transitions.
 */
public record TransitionContext(
    boolean cascading,
    Optional<String> cascadeParentCompoundId,
    Optional<OutcomeDisposition> disposition) {

  public static TransitionContext standard() {
    return new TransitionContext(false, Optional.empty(), Optional.empty());
  }

  public static TransitionContext withinCascade(String parentCompoundId) {
    return new TransitionContext(true, Optional.of(parentCompoundId), Optional.empty());
  }

  public static TransitionContext withDisposition(OutcomeDisposition disposition) {
    return new TransitionContext(false, Optional.empty(), Optional.of(disposition));
  }

  public boolean isCascading() {
    return cascading;
  }
}
