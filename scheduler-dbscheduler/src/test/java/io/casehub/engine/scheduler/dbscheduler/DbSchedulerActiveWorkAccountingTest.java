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
package io.casehub.engine.scheduler.dbscheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DbSchedulerActiveWorkAccountingTest {

  private DbSchedulerWorkerExecutionManager manager;

  @BeforeEach
  void setUp() {
    manager = new DbSchedulerWorkerExecutionManager();
  }

  @Test
  void twoTasksSameWorkerCase_countIndependently() {
    UUID caseId = UUID.randomUUID();
    String workerId = "worker-a";

    manager.trackStart(workerId, caseId);
    manager.trackStart(workerId, caseId);

    assertThat(manager.getActiveWorkCount(workerId)).isEqualTo(2);
  }

  @Test
  void firstToFinish_doesNotClearPeer() {
    UUID caseId = UUID.randomUUID();
    String workerId = "worker-a";

    manager.trackStart(workerId, caseId);
    manager.trackStart(workerId, caseId);
    manager.trackComplete(workerId, caseId);

    assertThat(manager.getActiveWorkCount(workerId)).isEqualTo(1);
    assertThat(manager.getActiveCaseIds(workerId)).containsExactly(caseId);
  }

  @Test
  void bothFinish_countDropsToZero() {
    UUID caseId = UUID.randomUUID();
    String workerId = "worker-a";

    manager.trackStart(workerId, caseId);
    manager.trackStart(workerId, caseId);
    manager.trackComplete(workerId, caseId);
    manager.trackComplete(workerId, caseId);

    assertThat(manager.getActiveWorkCount(workerId)).isZero();
    assertThat(manager.getActiveCaseIds(workerId)).isEmpty();
  }

  @Test
  void differentCases_trackedSeparately() {
    UUID caseA = UUID.randomUUID();
    UUID caseB = UUID.randomUUID();
    String workerId = "worker-a";

    manager.trackStart(workerId, caseA);
    manager.trackStart(workerId, caseB);

    assertThat(manager.getActiveWorkCount(workerId)).isEqualTo(2);
    assertThat(manager.getActiveCaseIds(workerId)).containsExactlyInAnyOrder(caseA, caseB);
  }

  @Test
  void completeWithoutStart_doesNotGoNegative() {
    UUID caseId = UUID.randomUUID();
    manager.trackComplete("worker-a", caseId);

    assertThat(manager.getActiveWorkCount("worker-a")).isZero();
  }
}
