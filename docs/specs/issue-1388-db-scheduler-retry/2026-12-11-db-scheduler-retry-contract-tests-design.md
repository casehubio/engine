# db-scheduler retry and contract tests

**Issue:** casehubio/engine#1388
**Findings:** PERS-F1, F14, F15, F21
**Scale:** M | **Complexity:** Med

## Problem

The db-scheduler backend has four confirmed defects that cause silent data loss, semantic divergence from the Quartz backend, and untested critical paths:

1. **Retries are silently dropped (F1, CRITICAL).** `DbSchedulerRetryService.reschedule` reuses the same instance id as the still-executing row. db-scheduler's `schedule()` delegates to `scheduleIfNotExists`, finds the picked row, and silently ignores the new schedule. The retry never fires; the case hangs.

2. **cancel/exists/schedule semantics diverge from Quartz (F14).** After a cron fire, `rescheduleIfCron` appends `#epochMillis` to the instance id. `cancel()` and `exists()` in `DbSchedulerJobScheduler` look for the bare id and miss the mutated one. `schedule()` on an existing id is a silent no-op (Quartz replaces). `rescheduleIfCron` has no case-state check, so cron chains keep firing for dead cases.

3. **Failure semantics differ per backend (F15).** `OneTimeTask` defaults to `OnFailureRetryLater(5m)`, retrying forever at the scheduler level. Worker retry is already handled by `RetryOrchestrator` at the application level — the scheduler-level retry is unintentional double-retry. Quartz one-shot tasks that fail are gone.

4. **Active-work accounting differs (F21).** db-scheduler tracks active work in a `CopyOnWriteArraySet<UUID>` per worker. Two tasks for the same worker+case count as one, and the first to finish clears the entry even if a peer is still running.

## Design

### F1: Fresh instance id per retry

**File:** `DbSchedulerRetryService.reschedule`

Change the instance id from `caseId:inputDataHash` to `caseId:inputDataHash#<epochMillis>`:

```java
private void reschedule(WorkerTaskData taskData, Duration delay) {
    // ...
    String instanceId = taskData.caseId() + ":" + taskData.inputDataHash()
        + "#" + Instant.now().plus(delay).toEpochMilli();
    // ...
}
```

This matches the pattern `rescheduleIfCron` already uses and guarantees uniqueness (retries have delay > 0).

### F14: Align cancel/exists/schedule semantics

**Files:** `DbSchedulerJobScheduler`, `DbSchedulerLifecycle`

#### cancel — prefix-based lookup

Replace the exact-match cancel loop with a prefix-based SQL query, matching the approach `cancelGroup` already uses:

```java
@Override
public boolean cancel(JobIdentifier jobId) {
    DataSource ds = lifecycle.getDataSource();
    Scheduler scheduler = lifecycle.getScheduler();
    String instanceId = toInstanceId(jobId);

    // Prefix match catches both bare id and cron-mutated id#epoch
    try (Connection conn = ds.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT task_name, task_instance FROM scheduled_tasks "
             + "WHERE task_instance = ? OR task_instance LIKE ?")) {
        ps.setString(1, instanceId);
        ps.setString(2, instanceId + "#%");
        // cancel all matching rows
    }
}
```

#### exists — prefix-based lookup

Same pattern:

```java
@Override
public boolean exists(JobIdentifier jobId) {
    DataSource ds = lifecycle.getDataSource();
    String instanceId = toInstanceId(jobId);

    try (Connection conn = ds.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT 1 FROM scheduled_tasks "
             + "WHERE (task_instance = ? OR task_instance LIKE ?) LIMIT 1")) {
        ps.setString(1, instanceId);
        ps.setString(2, instanceId + "#%");
        // ...
    }
}
```

#### schedule — replace semantics

Before scheduling, check existence and cancel if found:

```java
@Override
public void schedule(ScheduledJobRequest request) {
    // ...
    if (exists(request.getJobId())) {
        cancel(request.getJobId());
    }
    scheduler.schedule(task.instance(instanceId, jobData), executionTime);
}
```

#### rescheduleIfCron — case-state guard

Inject a case-state lookup (via `CrossTenantCaseInstanceRepository` or a lightweight state check) into `DbSchedulerLifecycle`. Before rescheduling, check if the case is terminal:

```java
private void rescheduleIfCron(TaskInstance<ScheduledJobData> inst) {
    String cron = inst.getData().cronExpression();
    if (cron == null) return;

    UUID caseId = inst.getData().caseId();
    if (caseId != null && isCaseTerminal(caseId)) {
        LOG.infof("Skipping cron reschedule — case %s is terminal", caseId);
        return;
    }
    // existing reschedule logic
}
```

The case id is available via `inst.getData().data().get("caseId")` — all job types (worker execution, scheduled trigger, signal trigger, milestone SLA) carry it in their data map.

### F15: Align failure semantics

**File:** `DbSchedulerLifecycle.createTasks`

Configure `OnFailureRemove` on all `OneTimeTask` definitions:

```java
workerExecutionTask =
    Tasks.oneTime(TASK_WORKER_EXECUTION, ScheduledJobData.class)
        .onFailure(new OnFailureRemove<>())
        .execute((inst, ctx) -> { ... });
```

This matches Quartz behavior: a failed one-shot is gone. Worker retry is owned by `RetryOrchestrator`, which schedules a new task instance with a fresh id (after F1 fix).

### F21: Align active-work accounting

**File:** `DbSchedulerWorkerExecutionManager`

Replace the `CopyOnWriteArraySet<UUID>` with an `AtomicInteger` counter per worker+case pair:

```java
private final ConcurrentHashMap<String, AtomicInteger> activeWorkCounts =
    new ConcurrentHashMap<>();

void trackStart(String workerId, UUID caseId) {
    activeWorkCounts
        .computeIfAbsent(workerId + ":" + caseId, k -> new AtomicInteger(0))
        .incrementAndGet();
}

void trackComplete(String workerId, UUID caseId) {
    String key = workerId + ":" + caseId;
    AtomicInteger count = activeWorkCounts.get(key);
    if (count != null && count.decrementAndGet() <= 0) {
        activeWorkCounts.remove(key);
    }
}
```

`getActiveWorkCount` sums counts for entries starting with `workerId:`. `getActiveCaseIds` collects distinct case UUIDs from entries starting with `workerId:` that have count > 0.

### Contract tests

**New tests in `JobSchedulerContractTest`:**
- `cancel_afterCronIdMutation_findsByPrefix` — schedule cron, simulate the `#epoch` mutation by inserting a row with the mutated id, verify cancel finds it
- `exists_afterCronIdMutation_findsByPrefix` — same for exists

**New tests in `DbSchedulerRetryServiceTest` (or new integration test):**
- Retry through a real `Scheduler` — submit a task with a known instance id, call reschedule with the same task data, verify a new row appears in `scheduled_tasks` with a different instance id

**Extended `WorkerExecutionManagerContractTest`:**
- `activeWorkCount_twoTasksSameWorkerCase_countsIndependently` — trackStart twice, verify count is 2, trackComplete once, verify count is 1

## Scope boundaries

- Durable datasource configuration (making db-scheduler persistent) is out of scope — that's issue #3.9.
- Quartz clustered-mode guard is out of scope — also #3.9.
- The `QuartzWorkerExecutionJobListener` no-op cleanup is out of scope.

## References

- `scheduler-dbscheduler/src/main/java/.../DbSchedulerRetryService.java` — F1 root cause
- `scheduler-dbscheduler/src/main/java/.../DbSchedulerJobScheduler.java` — F14 cancel/exists/schedule
- `scheduler-dbscheduler/src/main/java/.../DbSchedulerLifecycle.java` — F14 rescheduleIfCron, F15 task creation
- `scheduler-dbscheduler/src/main/java/.../DbSchedulerWorkerExecutionManager.java` — F21 active work tracking
- `common-core/src/main/java/.../RetryOrchestrator.java` — application-level retry (F15 context)
- `common-core/src/test/java/.../JobSchedulerContractTest.java` — existing contract tests
- `.notes/reviews/2026-11-28-engine-audit/08-persistence-schedulers-ledger.md` — findings F1, F14, F15, F21
