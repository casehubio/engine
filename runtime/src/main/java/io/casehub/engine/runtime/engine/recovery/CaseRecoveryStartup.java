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
package io.casehub.engine.runtime.engine.recovery;

import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

/**
 * Triggers case re-evaluation at real startup — after definitions are registered (priority 15/150)
 * and worker recovery (priority 22). Delegates to {@link
 * io.casehub.engine.runtime.engine.recovery.CaseRecoveryParticipant}, which loads all non-terminal
 * cases via the loader and submits evaluation mutations.
 */
@ApplicationScoped
public class CaseRecoveryStartup {

  private static final Logger LOG = Logger.getLogger(CaseRecoveryStartup.class);

  private final CaseRecoveryParticipant participant;

  @Inject
  public CaseRecoveryStartup(CaseRecoveryParticipant participant) {
    this.participant = participant;
  }

  void onStart(@Observes @Priority(160) StartupEvent event) {
    LOG.info("CaseRecoveryStartup: re-evaluating non-terminal cases after restart");
    participant.recover();
  }
}
