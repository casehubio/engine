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
package io.casehub.engine.runtime.quarkus;

import io.casehub.engine.common.internal.event.ActionGateApprovedEvent;
import io.casehub.engine.common.internal.event.CaseContextChangedEvent;
import io.casehub.engine.common.internal.event.GoalReachedEvent;
import io.casehub.engine.common.internal.event.MilestoneActivatedEvent;
import io.casehub.engine.common.internal.event.MilestoneCompletedEvent;
import io.casehub.engine.runtime.engine.handler.ActionGateApprovedHandler;
import io.casehub.engine.runtime.engine.handler.CaseContextChangedEventHandler;
import io.casehub.engine.runtime.engine.handler.GoalReachedEventHandler;
import io.casehub.engine.runtime.engine.handler.MilestoneActivatedEventHandler;
import io.casehub.engine.runtime.engine.handler.MilestoneCompletedEventHandler;
import io.casehub.engine.runtime.milestone.MilestoneLifecycleManager;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

/**
 * Registers handlers for direct dispatch, bypassing the Vert.x event bus for events where the
 * caller is already on an async thread and downstream concurrency is managed by
 * CaseEvaluationSerializer. See engine#1412 for the classification rationale.
 */
@ApplicationScoped
public class DirectDispatchRegistrar {

  @Inject VertxEventDispatcher dispatcher;
  @Inject CaseContextChangedEventHandler contextChangedHandler;
  @Inject MilestoneLifecycleManager milestoneLifecycleManager;
  @Inject GoalReachedEventHandler goalReachedHandler;
  @Inject MilestoneActivatedEventHandler milestoneActivatedHandler;
  @Inject MilestoneCompletedEventHandler milestoneCompletedHandler;
  @Inject ActionGateApprovedHandler actionGateApprovedHandler;

  void onStartup(@Observes StartupEvent ev) {
    // Phase 1: CONTEXT_CHANGED — hot path, two consumers both guarded by CaseEvaluationSerializer
    dispatcher.registerDirect(CaseContextChangedEvent.class, contextChangedHandler::handle);
    dispatcher.registerDirect(CaseContextChangedEvent.class, milestoneLifecycleManager::handle);

    // Phase 2: events dispatched from within serialized evaluation — single consumer each
    dispatcher.registerDirect(GoalReachedEvent.class, goalReachedHandler::handle);
    dispatcher.registerDirect(MilestoneActivatedEvent.class, milestoneActivatedHandler::handle);
    dispatcher.registerDirect(MilestoneCompletedEvent.class, milestoneCompletedHandler::handle);

    // Phase 3: ACTION_GATE_APPROVED — publisher already on async thread, single consumer
    dispatcher.registerDirect(ActionGateApprovedEvent.class, actionGateApprovedHandler::handle);
  }
}
