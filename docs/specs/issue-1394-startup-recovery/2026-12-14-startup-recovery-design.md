# Startup Recovery Design

**Issue:** casehubio/engine#1394
**Parent:** casehubio/engine#1380 (Phase 3, item 3.4)
**Findings:** LIFE-F13, EXEC-R5-02, EXEC-R5-03, CORE-F6
**Scale:** L | **Complexity:** High

## Problem

Startup recovery has six concrete gaps:

1. **Ordering:** Worker recovery (`@Priority(22)`) fires before YAML case definitions load (default priority ~2500+). Recovered workers can't find their `CaseDefinition`, causing "CaseDefinition not found" errors and fallback cache poisoning.

2. **Narrow scope:** Only `WORKER_SCHEDULED` events without any later progression are recovered. `WORKER_EXECUTION_STARTED` without a corresponding `COMPLETED`/`FAILED` (crash mid-execution) is treated as "progressed" and silently skipped.

3. **No case-state filter:** Workers for cancelled or completed cases are rescheduled. The recovery code never checks case state.

4. **Unbounded query:** `findByTypes(RELEVANT_RECOVERY_EVENTS)` loads the full cross-tenant event history — every scheduling and milestone event for every case ever created.

5. **Broken timeout:** `try-with-resources` on the executor calls `close()`, which waits for the submitted task. The 60s timeout fires, but startup still blocks until recovery finishes.

6. **No re-evaluation:** Non-terminal cases are not re-evaluated after restart. A case waiting for a signal or context change before the crash stays stuck.

## Solution

Three phases, each independently testable. Phase 1 is a prerequisite for Phase 2.

### Phase 1: Fix startup ordering

Create `EarlyDefinitionBootstrap` — a `@Priority(15)` `StartupEvent` observer in the engine's bootstrap package that triggers YAML definition registration before any scheduler or recovery participant.

```java
@ApplicationScoped
public class EarlyDefinitionBootstrap {

  @Inject CaseYamlRegistrar caseYamlRegistrar;
  @Inject @YamlMapper ObjectMapper objectMapper;

  void onStart(@Observes @Priority(15) StartupEvent event) {
    // Scan classpath for YAML case definitions and register them.
    // Uses the same registration path as ClasspathBootstrap but fires
    // before schedulers (20) and recovery (22).
    scanAndRegister(caseYamlRegistrar);
  }
}
```

**Guard against double registration:** `ClasspathBootstrap` fires later at default priority. `CaseDefinitionRegistry.registerCaseDefinition()` already handles duplicate registration (same namespace+name+version) by logging and skipping. The early bootstrap ensures definitions are present for recovery; the platform bootstrap is a no-op for already-registered definitions.

**Updated startup order:**

| Priority | Component | Change |
|----------|-----------|--------|
| 10 | DefaultCaseDefinitionRegistry | CDI beans (unchanged) |
| 10 | DbSchedulerLifecycle | (unchanged) |
| **15** | **EarlyDefinitionBootstrap** | **NEW — YAML definitions** |
| 20 | QuartzWorkerExecutionManager | (unchanged) |
| 22 | WorkerRecoveryCoordinator | Worker recovery (unchanged trigger, fixed internals) |
| 25 | HumanTaskRecoveryService | (unchanged) |
| 30 | PendingWorkRegistryStartup | (unchanged) |
| 150 | CaseHubClassRegistrar | Jandex scan (unchanged) |
| **160** | **CaseRecoveryParticipant** | **NEW — case re-evaluation at boot** |
| default | ClasspathBootstrap | Platform YAML (now a no-op for cases) |

### Phase 2: Fix worker recovery

Replace the unbounded, narrow recovery in `DefaultWorkerExecutionRecoveryService.recoverPendingScheduledWorkers()`.

#### 2a. Bounded, per-case queries

Replace the global `findByTypes()` with per-case queries scoped to non-terminal cases:

```java
public void recoverPendingScheduledWorkers() {
  List<CaseInstance> nonTerminal = crossTenantRepository.findNonTerminal(BATCH_SIZE);
  for (CaseInstance ci : nonTerminal) {
    recoverWorkersForCase(ci);
  }
}
```

Each `recoverWorkersForCase` queries only that case's scheduling events via the existing `EventLogRepository.findByCaseAndTypes()`.

#### 2b. Case-state filter

Only recover workers for cases in `RUNNING` or `WAITING` state. Skip `CANCELLED`, `COMPLETED`, `FAULTED`, `SUSPENDED`. Log skipped cases at DEBUG level.

#### 2c. STARTED-without-outcome recovery

Currently, any event after `WORKER_SCHEDULED` (including `STARTED`) marks the execution as "progressed" and skips recovery. The fix distinguishes between progression and completion:

**Completed outcomes** (skip recovery): `WORKER_EXECUTION_COMPLETED`, `WORKER_EXECUTION_FAILED`
**In-progress** (needs classification): `WORKER_EXECUTION_STARTED` without a later completed/failed event

For in-progress workers, look up the binding's `SideEffectClassification` from the `CaseDefinition`:

| Classification | Recovery action |
|----------------|-----------------|
| `IDEMPOTENT` | Reschedule the worker |
| `NON_IDEMPOTENT` | Transition the case to `FAULTED` with reason "non-idempotent worker crashed mid-execution" |
| `UNKNOWN` | Use config `casehub.engine.recovery.unknown-side-effect-policy` (default: `fault`) |

**Binding lookup path:** `WORKER_SCHEDULED` event metadata contains `bindingName`. Look up the case's `CaseDefinition` via `CaseDefinitionRegistry.getCaseDefinition(caseInstance.getCaseMetaModel())`, then find the binding by name. If the definition or binding is not found (edge case — definition removed between runs), treat as `UNKNOWN`.

#### 2d. Working timeout

Replace try-with-resources with explicit executor lifecycle:

```java
void triggerRecovery() {
  var executor = Executors.newVirtualThreadPerTaskExecutor();
  try {
    var future = executor.submit(
        () -> recoveryService.recoverPendingScheduledWorkers());
    future.get(recoveryTimeout.toMillis(), TimeUnit.MILLISECONDS);
    status = RecoveryStatus.COMPLETED;
  } catch (TimeoutException t) {
    status = RecoveryStatus.TIMED_OUT;
    LOG.errorf("Worker recovery timed out after %s — proceeding", recoveryTimeout);
  } catch (Exception t) {
    status = RecoveryStatus.FAILED;
    LOG.errorf(t, "Worker recovery failed — proceeding");
  } finally {
    executor.shutdownNow();
  }
}
```

`shutdownNow()` interrupts running tasks and returns immediately. Startup proceeds regardless of recovery outcome — cases will be re-evaluated by Phase 3.

### Phase 3: Case re-evaluation at real startup

Add a `StartupEvent` observer method to `CaseRecoveryParticipant` at `@Priority(160)` — after definitions (15/150) and worker recovery (22):

```java
void onStart(@Observes @Priority(160) StartupEvent event) {
  recover();
}
```

`CaseRecoveryParticipant.recover()` already:
1. Loads non-terminal cases via `loader.load()` (full rehydration)
2. Reconstructs attempt maps from `WORKER_SCHEDULED` events
3. Submits `CaseMutation.Evaluation` for each case

This ensures every non-terminal case gets a `CONTEXT_CHANGED`-equivalent evaluation after restart, picking up any signals, goal conditions, or context changes that weren't processed before the crash.

**Idempotency with `simulateRestart()`:** The method is already safe to call multiple times — `loader.load()` is cache-first, attempt reconstruction is additive, and `CaseMutation.Evaluation` is idempotent. The `StartupEvent` path runs at real boot; the `simulateRestart()` path runs in tests. They don't overlap.

## Configuration

| Property | Default | Description |
|----------|---------|-------------|
| `casehub.engine.recovery.timeout` | `60s` | Maximum time for worker recovery before proceeding (existing) |
| `casehub.engine.recovery.unknown-side-effect-policy` | `fault` | Policy for STARTED-without-outcome workers with `UNKNOWN` classification: `fault` or `reschedule` |

## Test Plan

### Unit tests

- `EarlyDefinitionBootstrapTest`: definitions are registered after the observer fires
- `DefaultWorkerExecutionRecoveryServiceTest` (extend existing):
  - STARTED-without-outcome with IDEMPOTENT binding → rescheduled
  - STARTED-without-outcome with NON_IDEMPOTENT binding → case faulted
  - STARTED-without-outcome with UNKNOWN binding + policy=fault → case faulted
  - STARTED-without-outcome with UNKNOWN binding + policy=reschedule → rescheduled
  - COMPLETED/FAILED workers → not rescheduled (existing, verify preserved)
  - Only RUNNING/WAITING cases recovered, not CANCELLED/COMPLETED/FAULTED
- `WorkerRecoveryCoordinatorTest`: timeout fires → `shutdownNow()` called, startup proceeds

### Integration tests (JPA restart profile)

- `StartupRecoveryOrderingTest`: definitions are available when recovery runs — create a YAML-defined case, persist a WORKER_SCHEDULED event, simulate restart, verify the worker is recovered (not "definition not found")
- `CaseRecoveryParticipantStartupTest`: non-terminal case gets re-evaluated after restart via the `@StartupEvent` path
- `StartedWithoutOutcomeRecoveryTest`: crash a worker mid-execution (STARTED event, no completion), restart, verify IDEMPOTENT is rescheduled and NON_IDEMPOTENT is faulted

## Files Changed

| File | Change |
|------|--------|
| `runtime/src/main/java/.../bootstrap/EarlyDefinitionBootstrap.java` | **New** — `@Priority(15)` YAML definition trigger |
| `runtime/src/main/java/.../recovery/DefaultWorkerExecutionRecoveryService.java` | Bounded per-case queries, state filter, STARTED-without-outcome classification |
| `runtime/src/main/java/.../recovery/WorkerRecoveryCoordinator.java` | `shutdownNow()` timeout fix |
| `runtime-core/src/main/java/.../recovery/CaseRecoveryParticipant.java` | Add `@Observes @Priority(160) StartupEvent` method |
| `common-core/src/main/java/.../spi/CrossTenantCaseInstanceRepository.java` | Possibly add `findNonTerminal()` if not already there |

## Out of Scope

- Worker cancellation on terminal transitions (audit F8, F14) — separate issue
- Predicate-based completion (F1) — separate issue
- Settlement/quiescence accounting fixes (F20) — separate issue
- Event-loop execution fix for gate approval (F12) — separate issue

## References

- `runtime/src/main/java/io/casehub/engine/runtime/engine/recovery/WorkerRecoveryCoordinator.java` — current recovery entry point
- `runtime/src/main/java/io/casehub/engine/runtime/engine/recovery/DefaultWorkerExecutionRecoveryService.java` — current unbounded recovery
- `runtime-core/src/main/java/io/casehub/engine/runtime/engine/recovery/CaseRecoveryParticipant.java` — case re-evaluation participant
- `runtime/src/main/java/io/casehub/engine/runtime/bootstrap/CaseYamlRegistrar.java` — YAML definition registration
- `parent/casehub-platform-bootstrap/src/main/java/io/casehub/platform/bootstrap/ClasspathBootstrap.java` — platform bootstrap coordinator
- `api/src/main/java/io/casehub/api/model/SideEffectClassification.java` — existing classification enum
- `.notes/reviews/2026-11-28-engine-audit/01-lifecycle-handlers.md` — F13 finding
- casehubio/engine#1394
- casehubio/engine#1380
