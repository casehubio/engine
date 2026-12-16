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
package io.casehub.engine.runtime.restart;

import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.common.spi.PlanModelStore;
import io.casehub.engine.planning.registry.BlackboardRegistry;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.Produces;

/**
 * Supplies {@link BlackboardRegistry} for tests in this module. The production producer lives in
 * the planning module, which depends on this module and so cannot be on its test classpath. Enabled
 * globally (no other bean of this type exists here) because every Quarkus test app in this module
 * indexes {@link PlanModelDurabilityTest} and validates its injection points.
 */
@Alternative
@Priority(1)
public class RestartPlanningProducers {

  @Produces
  @ApplicationScoped
  BlackboardRegistry blackboardRegistry(
      PlanModelStore planModelStore, EventLogRepository eventLogRepository) {
    return new BlackboardRegistry(planModelStore, eventLogRepository);
  }
}
