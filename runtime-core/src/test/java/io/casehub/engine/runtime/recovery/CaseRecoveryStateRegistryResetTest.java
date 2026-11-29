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

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.engine.common.spi.Resettable;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CaseRecoveryStateRegistryResetTest {

  @Test
  void implements_resettable() {
    assertThat(new CaseRecoveryStateRegistry()).isInstanceOf(Resettable.class);
  }

  @Test
  void reset_clears_all_states() {
    var registry = new CaseRecoveryStateRegistry();
    UUID caseId = UUID.randomUUID();
    registry.getOrCreate(caseId);
    assertThat(registry.find(caseId)).isNotNull();

    ((Resettable) registry).reset();

    assertThat(registry.find(caseId)).isNull();
  }
}
