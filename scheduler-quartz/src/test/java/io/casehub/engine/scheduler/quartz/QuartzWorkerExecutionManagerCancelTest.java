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
package io.casehub.engine.scheduler.quartz;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.impl.matchers.GroupMatcher;

class QuartzWorkerExecutionManagerCancelTest {

  @Test
  void cancel_deletes_jobs_in_case_group() throws SchedulerException {
    Scheduler scheduler = mock(Scheduler.class);
    var manager = new QuartzWorkerExecutionManager(scheduler);
    UUID caseId = UUID.randomUUID();
    String group = caseId.toString();
    JobKey key1 = new JobKey("job1", group);
    JobKey key2 = new JobKey("job2", group);
    when(scheduler.getJobKeys(GroupMatcher.groupEquals(group))).thenReturn(Set.of(key1, key2));
    when(scheduler.deleteJob(any())).thenReturn(true);

    boolean result = manager.cancel(caseId, "binding", UUID.randomUUID());

    assertTrue(result);
    verify(scheduler).deleteJob(key1);
    verify(scheduler).deleteJob(key2);
  }

  @Test
  void cancel_returns_false_when_no_jobs_found() throws SchedulerException {
    Scheduler scheduler = mock(Scheduler.class);
    var manager = new QuartzWorkerExecutionManager(scheduler);
    UUID caseId = UUID.randomUUID();
    when(scheduler.getJobKeys(any())).thenReturn(Set.of());

    boolean result = manager.cancel(caseId, null, null);

    assertFalse(result);
  }

  @Test
  void cancel_returns_false_on_scheduler_exception() throws SchedulerException {
    Scheduler scheduler = mock(Scheduler.class);
    var manager = new QuartzWorkerExecutionManager(scheduler);
    UUID caseId = UUID.randomUUID();
    when(scheduler.getJobKeys(any())).thenThrow(new SchedulerException("test"));

    boolean result = manager.cancel(caseId, null, null);

    assertFalse(result);
  }
}
