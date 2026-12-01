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
package io.casehub.engine.runtime.worker;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.casehub.engine.common.spi.scheduler.WorkerExecutionManager;
import io.casehub.engine.common.spi.scheduler.WorkerExecutionRoutingStrategy;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CompositeWorkerExecutionManagerCancelTest {

  @Test
  void cancel_delegates_to_all_backends() {
    var routing = mock(WorkerExecutionRoutingStrategy.class);
    var backend1 = mock(WorkerExecutionManager.class);
    var backend2 = mock(WorkerExecutionManager.class);
    UUID caseId = UUID.randomUUID();
    UUID attemptId = UUID.randomUUID();
    when(backend1.cancel(caseId, "binding", attemptId)).thenReturn(true);
    when(backend2.cancel(caseId, "binding", attemptId)).thenReturn(false);

    var composite = new CompositeWorkerExecutionManager(routing, List.of(backend1, backend2));
    boolean result = composite.cancel(caseId, "binding", attemptId);

    assertTrue(result);
    verify(backend1).cancel(caseId, "binding", attemptId);
    verify(backend2).cancel(caseId, "binding", attemptId);
  }

  @Test
  void cancel_continues_on_backend_failure() {
    var routing = mock(WorkerExecutionRoutingStrategy.class);
    var backend1 = mock(WorkerExecutionManager.class);
    var backend2 = mock(WorkerExecutionManager.class);
    UUID caseId = UUID.randomUUID();
    when(backend1.cancel(any(), any(), any())).thenThrow(new RuntimeException("boom"));
    when(backend2.cancel(caseId, null, null)).thenReturn(true);

    var composite = new CompositeWorkerExecutionManager(routing, List.of(backend1, backend2));
    boolean result = composite.cancel(caseId, null, null);

    assertTrue(result);
  }

  @Test
  void cancel_returns_false_when_all_backends_return_false() {
    var routing = mock(WorkerExecutionRoutingStrategy.class);
    var backend1 = mock(WorkerExecutionManager.class);
    UUID caseId = UUID.randomUUID();
    when(backend1.cancel(any(), any(), any())).thenReturn(false);

    var composite = new CompositeWorkerExecutionManager(routing, List.of(backend1));
    boolean result = composite.cancel(caseId, null, null);

    assertFalse(result);
  }
}
