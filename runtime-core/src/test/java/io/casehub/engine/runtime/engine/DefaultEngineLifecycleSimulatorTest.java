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

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.engine.common.spi.EngineLifecycleSimulator;
import io.casehub.engine.common.spi.Resettable;
import io.casehub.engine.common.spi.StartupRecoveryParticipant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultEngineLifecycleSimulatorTest {

  @Test
  void simulateRestart_resets_then_recovers_in_priority_order() {
    List<String> callLog = new ArrayList<>();

    Resettable r1 = () -> callLog.add("reset:a");
    Resettable r2 = () -> callLog.add("reset:b");
    var resetService = new EngineResetService(List.of(r1, r2));

    StartupRecoveryParticipant high =
        new StartupRecoveryParticipant() {
          @Override
          public int priority() {
            return 30;
          }

          @Override
          public void recover() {
            callLog.add("recover:30");
          }
        };
    StartupRecoveryParticipant low =
        new StartupRecoveryParticipant() {
          @Override
          public int priority() {
            return 10;
          }

          @Override
          public void recover() {
            callLog.add("recover:10");
          }
        };

    EngineLifecycleSimulator simulator =
        new DefaultEngineLifecycleSimulator(resetService, List.of(high, low));

    simulator.simulateRestart();

    assertThat(callLog)
        .containsExactly(
            "reset:a", "reset:b",
            "recover:10", "recover:30");
  }

  @Test
  void simulateRestart_continues_on_recovery_failure() {
    List<String> callLog = new ArrayList<>();
    var resetService = new EngineResetService(List.of());

    StartupRecoveryParticipant failing =
        new StartupRecoveryParticipant() {
          @Override
          public int priority() {
            return 10;
          }

          @Override
          public void recover() {
            throw new RuntimeException("boom");
          }
        };
    StartupRecoveryParticipant healthy =
        new StartupRecoveryParticipant() {
          @Override
          public int priority() {
            return 20;
          }

          @Override
          public void recover() {
            callLog.add("recover:20");
          }
        };

    EngineLifecycleSimulator simulator =
        new DefaultEngineLifecycleSimulator(resetService, List.of(failing, healthy));

    simulator.simulateRestart();

    assertThat(callLog).containsExactly("recover:20");
  }
}
