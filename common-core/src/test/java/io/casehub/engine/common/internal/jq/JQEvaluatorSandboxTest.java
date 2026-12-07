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
package io.casehub.engine.common.internal.jq;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.engine.common.internal.config.NoOpConfigManager;
import io.casehub.engine.common.internal.config.NoOpSecretManager;
import org.junit.jupiter.api.Test;

class JQEvaluatorSandboxTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final JQEvaluator evaluator =
      new JQEvaluator(new NoOpSecretManager(), new NoOpConfigManager());

  @Test
  void output_exceeding_max_nodes_returns_error() throws Exception {
    ValidationResult result = evaluator.eval("range(10000)", MAPPER.createObjectNode());
    assertThat(result.ok()).as("should fail due to output limit").isFalse();
    assertThat(result.error()).contains("output limit");
  }

  @Test
  void output_within_bounds_succeeds() throws Exception {
    ValidationResult result = evaluator.eval("range(5)", MAPPER.createObjectNode());
    assertThat(result.ok()).isTrue();
    assertThat(result.output()).hasSize(5);
  }

  @Test
  void env_blocked_through_evaluator() throws Exception {
    ValidationResult result = evaluator.eval("env", MAPPER.createObjectNode());
    assertThat(result.ok()).as("env must be blocked").isFalse();
    assertThat(result.error()).contains("blocked");
  }
}
