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
package io.casehub.engine.runtime.engine;

import io.casehub.engine.common.spi.EngineLifecycleSimulator;
import io.casehub.engine.common.spi.StartupRecoveryParticipant;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.util.Comparator;
import java.util.List;
import org.jboss.logging.Logger;

@ApplicationScoped
public class DefaultEngineLifecycleSimulator implements EngineLifecycleSimulator {

  private static final Logger LOG = Logger.getLogger(DefaultEngineLifecycleSimulator.class);

  private final EngineResetService resetService;
  private final io.casehub.engine.common.spi.cache.CaseInstanceCache caseInstanceCache;
  private final List<StartupRecoveryParticipant> participants;

  @Inject
  public DefaultEngineLifecycleSimulator(
      EngineResetService resetService,
      io.casehub.engine.common.spi.cache.CaseInstanceCache caseInstanceCache,
      Instance<StartupRecoveryParticipant> participants) {
    this.resetService = resetService;
    this.caseInstanceCache = caseInstanceCache;
    this.participants =
        participants.stream()
            .sorted(Comparator.comparingInt(StartupRecoveryParticipant::priority))
            .toList();
  }

  DefaultEngineLifecycleSimulator(
      EngineResetService resetService, List<StartupRecoveryParticipant> participants) {
    this.resetService = resetService;
    this.caseInstanceCache = null;
    this.participants =
        participants.stream()
            .sorted(Comparator.comparingInt(StartupRecoveryParticipant::priority))
            .toList();
  }

  @Override
  public void simulateRestart() {
    LOG.info("Simulating restart — clearing in-memory state");
    resetService.reset();
    if (caseInstanceCache != null) {
      caseInstanceCache.clear();
    }

    LOG.infof("Running %d recovery participants", participants.size());
    for (StartupRecoveryParticipant p : participants) {
      try {
        p.recover();
      } catch (Exception e) {
        LOG.warnf(e, "Recovery failed for %s — continuing", p.getClass().getName());
      }
    }
    LOG.info("Simulated restart complete");
  }
}
