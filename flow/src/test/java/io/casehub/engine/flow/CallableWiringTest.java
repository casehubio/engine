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

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

/**
 * Verifies that all built-in {@code casehub:*} callables are registered in the {@link
 * CallableDispatchRegistry} after CDI boot. Companion to {@code WiringSmokeTest} in the runtime
 * module (which covers strategy resolution and bootstrap registrars). Refs casehubio/engine#1375.
 */
@QuarkusTest
class CallableWiringTest {

  @Inject CallableDispatchRegistry callableDispatchRegistry;

  @Inject CasehubDispatch casehubDispatch;
  @Inject CasehubJudgment casehubJudgment;
  @Inject CasehubAgentDispatch casehubAgentDispatch;

  @org.junit.jupiter.api.BeforeEach
  void forceEagerBeanCreation() {
    casehubDispatch.toString();
    casehubJudgment.toString();
    casehubAgentDispatch.toString();
  }

  @Test
  void casehub_dispatch_is_registered() {
    assertThat(callableDispatchRegistry.canHandle("casehub:dispatch"))
        .as("casehub:dispatch must be registered by CasehubDispatch")
        .isTrue();
  }

  @Test
  void casehub_judgment_is_registered() {
    assertThat(callableDispatchRegistry.canHandle("casehub:judgment"))
        .as("casehub:judgment must be registered by CasehubJudgment")
        .isTrue();
  }

  @Test
  void casehub_agent_is_registered() {
    assertThat(callableDispatchRegistry.canHandle("casehub:agent"))
        .as("casehub:agent must be registered by CasehubAgentDispatch")
        .isTrue();
  }
}
