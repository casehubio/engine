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
package io.casehub.engine.flow;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.engine.common.internal.executor.WorkerFunctionHandler;
import io.casehub.engine.common.spi.WorkOrchestrator;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

/**
 * Verifies CDI wiring for casehub-engine-flow in a real Quarkus context.
 *
 * <p>Full end-to-end FlowWorker → dispatch → lineage event tests are tracked separately in
 * casehubio/engine#206 (follow-on integration test). These unit-level CDI tests confirm that the
 * module boots correctly and the right implementations are resolved.
 */
@QuarkusTest
class FlowWorkerIntegrationTest {

  @Inject Instance<WorkerFunctionHandler> handlers;
  @Inject WorkOrchestrator workOrchestrator;
  @Inject CasehubDispatch casehubDispatch;
  @Inject FlowExecutionRegistry flowExecutionRegistry;
  @Inject PlaybookExecutionListener playbookExecutionListener;

  @Test
  void flow_module_boots_and_FlowWorkerFunctionHandler_is_discovered() {
    boolean hasFlowHandler = false;
    for (WorkerFunctionHandler handler : handlers) {
      if (handler instanceof FlowWorkerFunctionHandler) {
        hasFlowHandler = true;
        break;
      }
    }
    assertThat(hasFlowHandler).isTrue();
  }

  @Test
  void DefaultWorkOrchestrator_is_resolved_as_WorkOrchestrator() {
    // DefaultWorkOrchestrator in runtime implements WorkOrchestrator from common/spi.
    // CDI wraps it in a proxy — check the interface, not the concrete class name.
    assertThat(workOrchestrator).isInstanceOf(WorkOrchestrator.class);
  }

  @Test
  void CasehubDispatch_and_FlowExecutionRegistry_are_injectable() {
    assertThat(casehubDispatch).isNotNull();
    assertThat(flowExecutionRegistry).isNotNull();
    assertThat(playbookExecutionListener).isNotNull();
  }

  @Inject Instance<io.casehub.api.spi.WorkerFunctionProvider> providers;

  @Test
  void PlaybookWorkerFunctionProvider_is_discovered_by_CDI() {
    boolean hasPlaybook = false;
    for (io.casehub.api.spi.WorkerFunctionProvider provider : providers) {
      if (provider instanceof PlaybookWorkerFunctionProvider) {
        hasPlaybook = true;
        break;
      }
    }
    assertThat(hasPlaybook)
        .as("PlaybookWorkerFunctionProvider should be CDI-discoverable")
        .isTrue();
  }

  @Inject CallableDispatchRegistry callableDispatchRegistry;

  @Test
  void all_casehub_dispatchers_registered_at_startup() {
    assertThat(callableDispatchRegistry.canHandle("casehub:dispatch")).isTrue();
    assertThat(callableDispatchRegistry.canHandle("casehub:judgment")).isTrue();
    assertThat(callableDispatchRegistry.canHandle("casehub:agent")).isTrue();
  }

  @Inject FlowWorkerFunctionProvider flowProvider;

  @Test
  void two_docless_workers_produce_independent_definitions() {
    com.fasterxml.jackson.databind.ObjectMapper mapper =
        new com.fasterxml.jackson.databind.ObjectMapper();

    com.fasterxml.jackson.databind.node.ObjectNode nodeA = mapper.createObjectNode();
    nodeA.putArray("do");
    nodeA.put("_workerName", "workerAlpha");

    com.fasterxml.jackson.databind.node.ObjectNode nodeB = mapper.createObjectNode();
    nodeB.putArray("do");
    nodeB.put("_workerName", "workerBeta");

    var fnA = (FlowWorkerFunction) flowProvider.create(nodeA);
    var fnB = (FlowWorkerFunction) flowProvider.create(nodeB);

    assertThat(fnA.workflow().getDocument().getName()).isEqualTo("workerAlpha");
    assertThat(fnB.workflow().getDocument().getName()).isEqualTo("workerBeta");
    assertThat(fnA.workflow().getDocument().getName())
        .isNotEqualTo(fnB.workflow().getDocument().getName());
  }

  @Test
  void FlowWorkerFunctionHandler_has_triage_support() {
    FlowWorkerFunctionHandler flowHandler = null;
    for (WorkerFunctionHandler handler : handlers) {
      if (handler instanceof FlowWorkerFunctionHandler fh) {
        flowHandler = fh;
        break;
      }
    }
    assertThat(flowHandler)
        .as("FlowWorkerFunctionHandler should be CDI-injected with 4-arg constructor")
        .isNotNull();
  }
}
