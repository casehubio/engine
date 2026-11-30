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
package io.casehub.engine.resilience.timeout;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.api.model.event.EventStreamType;
import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.event.CaseMutation;
import io.casehub.engine.common.internal.event.CaseStatusChanged;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.CaseMutationSubmitter;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import java.time.Instant;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Scheduled scanner that faults RUNNING cases whose {@link
 * io.casehub.api.context.PropagationContext} budget is exhausted.
 *
 * <p>The budget deadline is set at case creation time by {@code CaseHubReactor} using the {@code
 * casehub.resilience.timeout.max-duration} config property. Cases without a propagation context
 * (e.g. restored from persistence before this feature was introduced) are skipped — no budget means
 * no timeout.
 *
 * <p>Cases that exceed the budget submit a {@link CaseMutation.Timeout} through the serialiser. The
 * serialiser validates the case is not already terminal before executing the timeout handler.
 */
public class CaseTimeoutEnforcer {

  private static final Logger LOG = Logger.getLogger(CaseTimeoutEnforcer.class);

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final CaseInstanceCache cache;
  private final EventDispatcher eventDispatcher;
  private final CaseInstanceRepository caseInstanceRepository;
  private final CaseMutationSubmitter caseMutationSubmitter;

  public CaseTimeoutEnforcer(
      CaseInstanceCache cache,
      EventDispatcher eventDispatcher,
      CaseInstanceRepository caseInstanceRepository,
      CaseMutationSubmitter caseMutationSubmitter) {
    this.cache = cache;
    this.eventDispatcher = eventDispatcher;
    this.caseInstanceRepository = caseInstanceRepository;
    this.caseMutationSubmitter = caseMutationSubmitter;
  }

  /**
   * Scheduled scan. Iterates all cached RUNNING cases and faults any whose {@code
   * PropagationContext} budget is exhausted.
   *
   * <p>Called every second by default; override with {@code
   * casehub.resilience.timeout.check-interval}.
   */
  public void scanForTimeouts() {
    for (CaseInstance instance : cache.getAll()) {
      if (instance.getState() != CaseStatus.RUNNING) {
        continue;
      }
      if (instance.getPropagationContext() == null
          || !instance.getPropagationContext().isBudgetExhausted()) {
        continue;
      }

      UUID caseId = instance.getUuid();
      LOG.warnf("Case %s budget exhausted — transitioning to FAULTED", caseId);

      caseMutationSubmitter.submit(
          new CaseMutation.Timeout(
              caseId, instance.tenancyId, null, null, caseInstance -> handleTimeout(caseInstance)));
    }
  }

  private void handleTimeout(CaseInstance caseInstance) {
    Instant now = Instant.now();
    String oldStatus = caseInstance.getState().name();
    caseInstance.trySetTerminalState(CaseStatus.FAULTED);

    EventLog eventLog = new EventLog();
    eventLog.setEventType(CaseHubEventType.CASE_FAULTED);
    eventLog.setCaseId(caseInstance.getUuid());
    eventLog.setStreamType(EventStreamType.CASE);
    eventLog.setTimestamp(now);
    eventLog.setMetadata(OBJECT_MAPPER.createObjectNode().put("reason", "timeout"));

    caseInstanceRepository.updateStateAndAppendEvent(
        caseInstance, eventLog, caseInstance.tenancyId);
    eventDispatcher.dispatch(
        new CaseStatusChanged(caseInstance, oldStatus, CaseStatus.FAULTED.name()));
  }
}
