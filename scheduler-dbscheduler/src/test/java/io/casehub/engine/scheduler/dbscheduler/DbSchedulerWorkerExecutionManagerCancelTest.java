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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.kagkarlsson.scheduler.Scheduler;
import java.lang.reflect.Field;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DbSchedulerWorkerExecutionManagerCancelTest {

  private DbSchedulerWorkerExecutionManager manager;
  private Scheduler scheduler;

  @BeforeEach
  void setUp() throws Exception {
    manager = new DbSchedulerWorkerExecutionManager();
    DbSchedulerLifecycle lifecycle = mock(DbSchedulerLifecycle.class);
    scheduler = mock(Scheduler.class);
    when(lifecycle.getScheduler()).thenReturn(scheduler);

    inject(manager, "lifecycle", lifecycle);
  }

  @Test
  void cancel_returns_false_when_no_tracked_instances() {
    boolean result = manager.cancel(UUID.randomUUID(), null, null);
    assertFalse(result);
  }

  @Test
  void cancel_returns_true_and_cancels_tracked_instance() throws Exception {
    UUID caseId = UUID.randomUUID();
    trackInstance(caseId, caseId + ":hash1");

    boolean result = manager.cancel(caseId, null, null);

    assertTrue(result);
    verify(scheduler).cancel(any());
  }

  @Test
  void cancel_clears_tracked_instances_so_second_cancel_returns_false() throws Exception {
    UUID caseId = UUID.randomUUID();
    trackInstance(caseId, caseId + ":hash1");

    manager.cancel(caseId, null, null);
    boolean result = manager.cancel(caseId, null, null);

    assertFalse(result);
  }

  @SuppressWarnings("unchecked")
  private void trackInstance(UUID caseId, String instanceId) throws Exception {
    Field field = DbSchedulerWorkerExecutionManager.class.getDeclaredField("scheduledInstanceIds");
    field.setAccessible(true);
    ConcurrentHashMap<UUID, CopyOnWriteArraySet<String>> map =
        (ConcurrentHashMap<UUID, CopyOnWriteArraySet<String>>) field.get(manager);
    CopyOnWriteArraySet<String> ids = new CopyOnWriteArraySet<>();
    ids.add(instanceId);
    map.put(caseId, ids);
  }

  private static void inject(Object target, String fieldName, Object value) throws Exception {
    Field field = target.getClass().getDeclaredField(fieldName);
    field.setAccessible(true);
    field.set(target, value);
  }
}
