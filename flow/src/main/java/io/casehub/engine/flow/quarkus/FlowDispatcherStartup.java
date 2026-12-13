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
package io.casehub.engine.flow.quarkus;

import io.casehub.engine.flow.CallableDispatchRegistry;
import io.casehub.engine.flow.CasehubAgentDispatch;
import io.casehub.engine.flow.CasehubDispatch;
import io.casehub.engine.flow.CasehubJudgment;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

@ApplicationScoped
public class FlowDispatcherStartup {

  private static final Logger LOG = Logger.getLogger(FlowDispatcherStartup.class);

  @Inject CasehubDispatch dispatch;
  @Inject CasehubJudgment judgment;
  @Inject CasehubAgentDispatch agentDispatch;
  @Inject CallableDispatchRegistry registry;

  void onStart(@Observes @Priority(100) StartupEvent event) {
    io.casehub.engine.flow.CasehubFlowContext.init(dispatch, registry);
    LOG.infof(
        "Flow dispatchers registered: casehub:dispatch=%s, casehub:judgment=%s, casehub:agent=%s",
        registry.canHandle("casehub:dispatch"),
        registry.canHandle("casehub:judgment"),
        registry.canHandle("casehub:agent"));
  }
}
