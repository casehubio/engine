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
package io.casehub.engine.runtime.recovery;

import io.casehub.api.model.CaseStatus;
import io.casehub.api.spi.CaseChannelProvider;
import io.casehub.api.spi.event.EventDispatcher;
import io.casehub.engine.common.internal.event.CaseStatusChanged;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.runtime.engine.CaseCompletionTracker;
import io.casehub.engine.runtime.scheduler.SchedulerService;
import java.util.Optional;
import java.util.UUID;
import org.jboss.logging.Logger;

@jakarta.enterprise.context.ApplicationScoped
public class CaseRecoveryService {

  private static final Logger LOG = Logger.getLogger(CaseRecoveryService.class);

  private final io.casehub.engine.runtime.engine.loader.CaseInstanceLoader caseInstanceLoader;
  private final CaseCompletionTracker caseCompletionTracker;
  private final EventDispatcher eventDispatcher;
  private final CaseInstanceRepository caseInstanceRepository;
  private final CaseChannelProvider caseChannelProvider;
  private final SchedulerService schedulerService;

  @jakarta.inject.Inject
  public CaseRecoveryService(
      io.casehub.engine.runtime.engine.loader.CaseInstanceLoader caseInstanceLoader,
      CaseCompletionTracker caseCompletionTracker,
      EventDispatcher eventDispatcher,
      CaseInstanceRepository caseInstanceRepository,
      CaseChannelProvider caseChannelProvider,
      SchedulerService schedulerService) {
    this.caseInstanceLoader = caseInstanceLoader;
    this.caseCompletionTracker = caseCompletionTracker;
    this.eventDispatcher = eventDispatcher;
    this.caseInstanceRepository = caseInstanceRepository;
    this.caseChannelProvider = caseChannelProvider;
    this.schedulerService = schedulerService;
  }

  public Optional<CaseInstance> unfault(UUID caseId) {
    CaseInstance instance = caseInstanceLoader.load(caseId, null);
    if (instance == null) {
      LOG.warnf("Unfault: case not found: %s", caseId);
      return Optional.empty();
    }
    if (instance.getState() == CaseStatus.CANCELLED) {
      LOG.warnf(
          "Cannot recover CANCELLED case %s — cancellation is an administrative "
              + "decision. Start a new instance with the same context to retry.",
          caseId);
      return Optional.empty();
    }
    if (instance.getState() != CaseStatus.FAULTED) {
      LOG.warnf("Unfault: case %s is %s, not FAULTED", caseId, instance.getState());
      return Optional.empty();
    }

    String oldStatus = instance.getState().name();
    instance.setState(CaseStatus.RUNNING);

    caseInstanceRepository.update(instance, instance.tenancyId);

    caseCompletionTracker.remove(caseId);
    caseCompletionTracker.register(caseId);

    caseChannelProvider.openChannel(caseId, "coordination");
    schedulerService.registerScheduledTriggers(instance);

    eventDispatcher.dispatch(new CaseStatusChanged(instance, oldStatus, CaseStatus.RUNNING.name()));

    LOG.infof("Case unfaulted: caseId=%s (%s → RUNNING)", caseId, oldStatus);
    return Optional.of(instance);
  }
}
