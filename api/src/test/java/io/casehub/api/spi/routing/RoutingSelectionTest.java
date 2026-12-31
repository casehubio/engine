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
package io.casehub.api.spi.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class RoutingSelectionTest {

  @Test
  void convenienceConstructorSetsSkippedTiersToNull() {
    var candidate = new RoutingSelection.Candidate("w1", 0.9, "blended", "reason");
    var selection = new RoutingSelection("composable", candidate, List.of());
    assertThat(selection.skippedTiers()).isNull();
  }

  @Test
  void fullConstructorPreservesSkippedTiers() {
    var candidate = new RoutingSelection.Candidate("w1", 0.9, "mechanical", "reason");
    var selection = new RoutingSelection("composable", candidate, List.of(), List.of("llm"));
    assertThat(selection.skippedTiers()).containsExactly("llm");
  }
}
