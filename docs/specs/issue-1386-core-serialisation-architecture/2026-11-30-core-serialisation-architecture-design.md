# Core Serialisation Architecture Design

**Issue:** casehubio/engine#1386 (parent: #1379 Phase 2)
**Date:** 2026-11-30
**Scope:** Items 2.1+2.2+2.3 (single-node correctness) + 3.1–3.4 (restart survival)
**Scope note:** Issue #1386 tracks Phase 2 items 2.1+2.2+2.3. Items 3.1–3.4 (Phase 3 restart survival) are included because the loader and recovery participant depend on the serialiser design — the components constrain each other and must be designed together. Issue #1386 will be updated to reflect the combined scope, or a sibling issue created for 3.1–3.4.
**Explicitly deferred:** Outbox-style durable event log, multi-node coordination

---

## 1. Problem Statement

The engine has ~200 audit findings that reduce to 5 root causes. This design addresses causes A, B, and C — the most critical for "a case must never hang silently."

**Cause A — Handler failures logged, not handled.** Most engine handlers wrap their body in `catch (Exception) { LOG.error }`. Events are at-most-once on an in-memory bus. Any exception after a worker finishes leaves the case RUNNING forever — no fault, no retry, no signal to waiters. (LIFE-F2, F3, F6; CORE-F1, F3; ROUT-R-01; EXEC-R5-06)

**Cause B — Per-case work not serialised, state unguarded.** Only binding evaluation goes through `CaseEvaluationSerializer`. Completions, status changes, milestones, gates, timeouts, and signals run concurrently against one shared mutable `CaseInstance`. `setState()` can overwrite a terminal state; late/duplicate worker results are applied to finished cases; timed-out workers are never cancelled. (LIFE-F7, F8, F19; CORE-F9; EXEC-R5-08, R5-18; SURF-F1)

**Cause C — No single way to load a case.** At least 4 code paths build a `CaseInstance` from the repository, each restoring a different subset. After restart under JPA, workers NPE, human decisions are discarded, and context snapshots are stale. (LIFE-F9, F10, F11; EXEC-R5-01, R5-02, R5-03, R5-05; SURF-F2; PERS-F2, F4)

### Scope boundary (D7)

All designs assume single-node, single-JVM execution. In-memory structures (ConcurrentHashMap in serialiser, CaseInstanceCacheImpl, CaseGate attempt maps) are authoritative for a running node. The EventLog is the persistent record and serves as the multi-node migration path. Multi-node distributed coordination is a future concern — the abstraction boundaries are designed to make that migration viable without redesigning the current decisions.

---

## 2. Architecture Overview

The design introduces four interlocking mechanisms:

### 2.1 Widened per-case serialiser (D1, D2, D9)

`CaseEvaluationSerializer` becomes the sole gateway for ALL per-case mutations. Every handler submits typed `CaseMutation` records (sealed interface: Evaluation, Completion, StatusChange, Timeout, SignalApply, GateResolution). The serialiser returns a sealed `MutationResult` with per-type feedback. The existing ConcurrentHashMap-of-CaseGates model is preserved — each case gets a gate that queues pending mutations and drains them serially. CaseInstance remains mutable; the serialiser's serial execution is the structural enforcement — handlers run inside the drain loop, no concurrent access to the same case's CaseInstance is possible. `CaseInstance.trySetTerminalState()` and its `stateLock` are preserved as defense-in-depth during migration — both mechanisms prevent terminal state overwrite, with the serialiser being the primary enforcement. Handlers that currently call `trySetTerminalState()` continue to do so without change. Once all mutations route through the serialiser, the stateLock can be evaluated for removal.

### 2.2 Failure taxonomy (D8)

The serialiser replaces catch-and-log with three-tier error classification:

| Exception type | Action | Log level |
|---|---|---|
| `CaseTerminatedException` | Discard (concurrent terminal race) | INFO |
| Transient infrastructure (DB timeout, connection refused) | Enqueue retry with exponential backoff via SchedulerService | WARN |
| All other exceptions (NPE, IllegalStateException, handler bugs) | Fault the case via `CaseStatusChanged(FAULTED)`, release trackers | ERROR |

Handlers are split into core sections (mutation, state transition — faults on failure) and observer sections (ledger, experience, personality signals — log WARN and continue). The serialiser enforces the taxonomy in the drain loop; individual handlers throw freely.

### 2.3 Attempt identity and cancellation (D4, D6)

Each dispatch generates a UUID `attemptId`, stored in EventLog (`WORKER_EXECUTION_STARTED`) and scheduler job data. `WorkflowExecutionCompleted` gains a new `UUID attemptId` field — this is a **breaking change** to the record: the canonical constructor, all four convenience constructors, and the `approved()` factory method must be updated. All callers (tests, adapters, the gate approval path) are migrated.

The serialiser's CaseGate tracks current attempts per binding (`Map<String, UUID> currentAttempts`). Stale completions are logged to EventLog as `WORKER_COMPLETION_STALE` and discarded. **`WORKER_COMPLETION_STALE` is a new constant** added to `CaseHubEventType` — downstream implications: event log filtering API documentation and GraphQL schema enum must be updated.

`WorkerExecutionManager` gains `cancel(caseId, bindingName, attemptId)` — called on terminal transitions and superseded dispatches.

### 2.4 CaseInstanceLoader and restart recovery (D3, D5)

One `CaseInstanceLoader` in runtime-core: `load(UUID, String)` (cache-first, DB fallback, full rehydration), `require()`, `evict()`. One shared `CaseInstanceMapper` replaces 4+ partial loading paths. Startup recovery via `CaseRecoveryParticipant` implementing `StartupRecoveryParticipant` SPI at `@Priority(50)`: scan non-terminal cases, rehydrate via loader, reconstruct attempts from EventLog, kick evaluation through serialiser. Context durability via snapshot-per-mutation in the same transaction as event log append.

---

## 3. Detailed Component Design

### 3.1 CaseMutation sealed interface

**Placement:** `common-core/internal/event/`

CaseMutation records are the type-safe mutation vocabulary for the platform — they define what operations can be performed on a case. This is analogous to existing event records (`CaseStatusChanged`, `WorkflowExecutionCompleted`) that live in common-core with handlers in runtime-core. Placing them in common-core is intentional: multiple modules submit mutations (resilience-core's `CaseTimeoutEnforcer`, runtime-core's handlers, potentially future modules). The sealed interface provides exhaustive pattern matching, first-class value passing, and extensibility without SPI method proliferation.

```java
public sealed interface CaseMutation {
    UUID caseId();

    record Evaluation(UUID caseId, Consumer<CaseInstance> evaluator, UUID signalId)
        implements CaseMutation {}
    record Completion(UUID caseId, UUID attemptId, String bindingName,
        Consumer<CaseInstance> handler) implements CaseMutation {}
    record StatusChange(UUID caseId, CaseStatus expectedOldStatus,
        CaseStatus newStatus, String reason,
        Consumer<CaseInstance> handler) implements CaseMutation {}
    record Timeout(UUID caseId, UUID attemptId, String bindingName,
        Consumer<CaseInstance> handler) implements CaseMutation {}
    record SignalApply(UUID caseId, UUID signalId,
        Consumer<CaseInstance> handler) implements CaseMutation {}
    record GateResolution(UUID caseId,
        Consumer<CaseInstance> handler) implements CaseMutation {}
}
```

All mutation types use `Consumer<CaseInstance>` — the handler receives the authoritative case from the serialiser via the loader. Handlers never fetch the case themselves. `Evaluation` uses `Consumer<CaseInstance>` (not `Runnable`): the evaluator closure captures everything it needs (signalId, contextSnapshot, changedLayer) except the CaseInstance, which is supplied by the serialiser. This ensures architectural consistency and prevents divergence when multi-node is introduced.

`StatusChange` carries `expectedOldStatus` for compare-and-set assertion. Under serial execution, the CAS check is defense-in-depth — `gate.lastKnownStatus` is authoritative. The CAS assertion fires when `expectedOldStatus != gate.lastKnownStatus`, rejecting the mutation with a `Rejected("state mismatch: expected X, actual Y")`. This satisfies the PLAN item 2.2 requirement: "One compare-and-set transition on CaseInstance that validates the expected old state and refuses to leave a terminal state."

**CaseMutationSubmitter SPI** — `common-core/spi/`

```java
public interface CaseMutationSubmitter {
    MutationResult submit(CaseMutation mutation);
}
```

Modules that need to submit mutations (resilience-core's `CaseTimeoutEnforcer`) inject `CaseMutationSubmitter`. The serialiser in runtime-core implements this SPI. This follows the existing pattern: common-core defines SPIs (`CaseInstanceCache`, `CaseInstanceRepository`, `WorkerExecutionManager`), runtime-core provides implementations.

### 3.2 MutationResult sealed interface

**Placement:** `common-core/internal/event/`

```java
public sealed interface MutationResult {
    record Queued(UUID caseId) implements MutationResult {}
    record EvaluationResult(Set<UUID> settledSignalIds) implements MutationResult {}
    record CompletionResult(boolean accepted, UUID attemptId) implements MutationResult {}
    record StatusChangeResult(boolean applied, CaseStatus previousState) implements MutationResult {}
    record TimeoutResult(boolean applied) implements MutationResult {}
    record SignalResult(boolean applied) implements MutationResult {}
    record GateResult(boolean applied) implements MutationResult {}
    record Rejected(String reason) implements MutationResult {}
}
```

`Queued` is returned when a mutation is accepted but cannot execute immediately (another mutation for the same case is already running). The caller knows the mutation was accepted; actual execution and result are handled internally by the drain loop. This is preferable to `Optional<MutationResult>` (which conflates "no result" with "queued") and `CompletableFuture<MutationResult>` (which adds threading complexity for callers that don't need to await).

### 3.3 Widened CaseEvaluationSerializer

The existing class structure is preserved. The class name may change to `CaseMutationSerializer` to reflect the widened scope — this is a naming decision for implementation, not a design constraint.

**CaseGate gains:**

```java
private static final class CaseGate {
    final UUID caseId;
    final Deque<CaseMutation> pendingMutations = new ArrayDeque<>();
    final Set<UUID> pendingSignalIds = new HashSet<>();
    final Map<String, UUID> currentAttempts = new HashMap<>();
    CaseStatus lastKnownStatus;
    boolean evaluating;
    boolean evictWhenDrained;
}
```

**submit(CaseMutation) flow:**

```
submit(CaseMutation mutation) → MutationResult:
  1. Acquire lifecycleLock
  2. Gate = gates.computeIfAbsent(caseId, CaseGate::new)
  3. If gate.evaluating → queue mutation in pendingMutations, return Queued(caseId)
     (for Evaluation: collect signalId into pendingSignalIds as before)
  4. gate.evaluating = true; activeEvaluations++
  5. Release lifecycleLock
  6. Pre-validation (inside serial context, outside lock):
     - Completion/Timeout: check attemptId against gate.currentAttempts[bindingName]
       If stale → log WORKER_COMPLETION_STALE to EventLog, return CompletionResult(false)/TimeoutResult(false)
     - StatusChange: CAS assertion — if expectedOldStatus != gate.lastKnownStatus
       → return Rejected("state mismatch: expected X, actual Y")
     - If gate.lastKnownStatus.isTerminal() and mutation is not StatusChange(terminal)
       → return Rejected("case is terminal")
     Compensation state handling:
     - COMPENSATING (active): accepts Completion mutations (compensating workers report back),
       StatusChange, Evaluation. Workers completing compensating steps submit through the serialiser.
     - COMPENSATED (terminal): rejects all non-terminal mutations via isTerminal() check.
     - COMPENSATION_FAULTED (active, not terminal): accepts mutations — allows intervention/retry.
  7. Run mutation handler (core path):
     - All types: run handler.accept(caseInstance) where caseInstance = loader.require(caseId)
  8. On success: update gate.lastKnownStatus if StatusChange
  9. On exception: classify per D8 error taxonomy (§2.2)
  10. Drain pending queue (existing drain loop, adapted for CaseMutation).
      Settlement tracking: for each drained Evaluation, the serialiser calls
      settlementTracker.markFullyDispatched(signalId) directly within the drain loop.
      Settlement tracking is internalized — callers no longer handle it from the return value.
      This is necessary because drained Evaluations intermixed with other mutation types
      cannot return settled signal IDs through a CompletionResult or other foreign result type.
  11. Return typed MutationResult for the initial mutation
```

**Error classification in the drain loop:**

```
try {
    runMutation(mutation);
} catch (CaseTerminatedException e) {
    LOG.infof("Terminal race for caseId=%s: %s", caseId, e.getMessage());
} catch (Exception e) {
    if (isTransient(e)) {
        LOG.warnf(e, "Transient failure for caseId=%s, scheduling retry", caseId);
        schedulerService.scheduleRetry(mutation, backoff);
    } else {
        LOG.errorf(e, "Core path failure for caseId=%s, faulting case", caseId);
        faultCase(caseId, e);
        releaseTrackers(caseId);
    }
}
```

Transient detection uses a utility method `isTransient(Exception)` that walks the cause chain — there is no `TransientException` wrapper class. The method returns true for: `PersistenceException` with `SQLTransientException` cause, `ConnectException`, `SocketTimeoutException`. Conservative — unknown exceptions fault.

### 3.4 WorkerExecutionManager.cancel()

**Placement:** `common-core/spi/scheduler/WorkerExecutionManager.java`

```java
default boolean cancel(UUID caseId, String bindingName, UUID attemptId) {
    return false;
}
```

Called by the serialiser in two situations:
1. **Terminal transition** — when a case reaches COMPLETED/FAULTED/CANCELLED, cancel all active attempts for that case (iterate `gate.currentAttempts`)
2. **Superseded dispatch** — when a new dispatch replaces a previous attempt for the same binding

**Quartz implementation:** `scheduler.interrupt(jobKey)` where jobKey is derived from `caseId + bindingName`.

**db-scheduler implementation:** `schedulerClient.cancel(taskInstance)` using the task instance ID built from `caseId + bindingName + attemptId`.

**CompositeWorkerExecutionManager:** delegates to the backing manager that `supports()` the capability.

### 3.5 CaseInstanceLoader

**Placement:** `runtime-core/internal/loader/`

```java
@ApplicationScoped
public class CaseInstanceLoader {
    @Inject CaseInstanceRepository repository;
    @Inject CaseInstanceCache cache;
    @Inject CaseInstanceMapper mapper;

    public CaseInstance load(UUID caseId, String tenancyId) {
        CaseInstance cached = cache.get(caseId);
        if (cached != null) return cached;

        CaseInstanceEntity entity = repository.findById(caseId, tenancyId);
        if (entity == null) return null;

        CaseInstance instance = mapper.toModel(entity);
        cache.put(caseId, instance);
        return instance;
    }

    public CaseInstance require(UUID caseId, String tenancyId) {
        CaseInstance instance = load(caseId, tenancyId);
        if (instance == null) throw new CaseNotFoundException(caseId);
        return instance;
    }

    public void evict(UUID caseId) {
        cache.remove(caseId);
    }
}
```

**SPI addition:** `CaseInstanceCache` gains `remove(UUID caseId)`. The current interface has `put()`, `get()`, `clear()`, `getAll()` — no per-case removal. This is a breaking SPI change affecting all implementations: `CaseInstanceCacheImpl` (runtime-core), `JsonCollectionCaseInstanceCache` (persistence-json), and any downstream implementors. PLAN item 3.7 already identifies this as a deliverable.

**Source of truth (D3):** `CaseInstanceCacheImpl` is the authoritative in-memory reference for a running case. The loader returns cached instances when present, loads from DB and populates the cache when not. The serialiser's CaseGate holds scheduling state (pending mutations, signal IDs, attempt map) but NOT the CaseInstance — the CaseInstance comes from the cache via the loader. No dual-reference inconsistency is possible because CaseGate never holds a CaseInstance reference.

**Eviction coordination:** The serialiser drives the eviction sequence. When a case reaches terminal state: (1) `serialiser.evict(caseId)` is called, which sets `evictWhenDrained = true` if a drain is in progress, or removes the CaseGate immediately if idle; (2) when the drain completes and `evictWhenDrained` is true, the serialiser removes the gate AND calls `loader.evict(caseId)`. The cache is never cleared while mutations are draining — this prevents `loader.require()` calls within the drain loop from hitting DB and getting a potentially stale snapshot. The serialiser owns the lifecycle; `loader.evict()` is never called independently.

**CaseInstanceMapper** — single class that handles ALL entity↔model translation. Restores: context (from snapshot JSON), propagation context, pending action gate, labels, types, exchange headers, version, createdAt, actorId, parentCaseId, parentPlanItemId. Used by all JPA repositories — `JpaCaseInstanceRepository`, `JpaCrossTenantCaseInstanceRepository`, `SpringJpaCaseInstanceRepository`, `SpringJpaCrossTenantCaseInstanceRepository`.

### 3.6 CaseRecoveryParticipant

**Placement:** `runtime-core/internal/recovery/`

```java
@ApplicationScoped
public class CaseRecoveryParticipant implements StartupRecoveryParticipant {
    @Inject CaseInstanceLoader loader;
    @Inject EventLogRepository eventLogRepository;
    @Inject CaseEvaluationSerializer serialiser;

    @Override public int priority() { return 50; }

    @Override public void recover() {
        // 1. Query non-terminal (caseId, tenancyId) pairs in configurable batches (default 100).
        //    The recovery query returns tenancyId alongside caseId — the existing
        //    CaseInstanceEntity.tenancyId column provides this. No cross-tenant loader
        //    variant is needed; the standard CaseInstanceLoader.load(UUID, String) works.
        // 2. For each batch:
        //    a. Rehydrate via CaseInstanceLoader.load(caseId, tenancyId)
        //    b. Reconstruct current attempts from EventLog:
        //       - Find latest WORKER_EXECUTION_STARTED per binding
        //       - Populate serialiser CaseGate.currentAttempts
        //    c. Submit CaseMutation.Evaluation for each case to kick the cycle
        // 3. On batch timeout: log WARN, schedule async retry via SchedulerService
    }
}
```

Priority 50 runs after WorkerRecoveryCoordinator (22) and PendingWorkRegistryStartup (30), before CaseHubClassRegistrar (150). Definition registration already happens at @Priority(10) on DefaultCaseDefinitionRegistry.

Integrates with `DefaultEngineLifecycleSimulator.simulateRestart()` for test coverage via the existing `StartupRecoveryParticipant` SPI.

**Batch timeout policy:** Log warning with batch details, continue startup, schedule async retry via SchedulerService. Cases not recovered in the initial scan are degraded (no active observations, signals, or convergence tracking) but will be fully restored on retry. Faulting healthy cases on timeout is too destructive; failing startup is too aggressive.

### 3.7 Context snapshot durability

Every context-mutating operation updates the persisted snapshot in the same transaction as the event log append.

```
// Inside the serialiser's serial context:
1. Apply output to CaseInstance context (in-memory)
2. Persist EventLog entry
3. Update CaseInstanceEntity.contextSnapshot in same transaction
```

**PropagationContext persistence:** New JSON column `propagation_context` on `CaseInstanceEntity`. The mapper handles serialisation/deserialisation. Child budget derivation uses the persisted deadline rather than recomputing from parent. **Flyway migration:** A new migration script (e.g. `V1.16.0__Add_Propagation_Context.sql`) is required in `persistence-hibernate/src/main/resources/db/migration/`. The column is nullable (`ALTER TABLE case_instance ADD COLUMN propagation_context jsonb`) — existing rows have null, populated on next mutation.

### 3.8 New types, SPI changes, and schema modifications

This section catalogues all additions and breaking changes introduced by this design. Items are grouped by module.

**common-core (new types):**
- `CaseMutation` sealed interface + 6 record types — `common-core/internal/event/`
- `MutationResult` sealed interface + 8 record types — `common-core/internal/event/`
- `CaseMutationSubmitter` SPI interface — `common-core/spi/`

**common-core (SPI additions):**
- `CaseInstanceCache.remove(UUID caseId)` — new method on existing SPI. Affects: `CaseInstanceCacheImpl`, `JsonCollectionCaseInstanceCache`, downstream implementors
- `WorkerExecutionManager.cancel(UUID caseId, String bindingName, UUID attemptId)` — new default method on existing SPI

**api (enum addition):**
- `CaseHubEventType.WORKER_COMPLETION_STALE` — new enum constant. Downstream: event log filtering API, GraphQL schema

**common-core (record modification — breaking):**
- `WorkflowExecutionCompleted` gains `UUID attemptId` field. All 4 convenience constructors and the `approved()` factory must be updated. All callers migrated.

**persistence (schema migration):**
- Flyway `V1.16.0__Add_Propagation_Context.sql`: `ALTER TABLE case_instance ADD COLUMN propagation_context jsonb`

---

## 4. Handler Migration Catalogue

Every handler that currently catches-and-logs or mutates CaseInstance outside the serialiser must be migrated.

| Handler | Current Problem | Migration |
|---------|----------------|-----------|
| `WorkflowExecutionCompletedHandler.handle()` | Catch-and-log wraps entire 200-line method; mutates CaseInstance directly | Submit `CaseMutation.Completion` with attemptId. Core: context output, event log, resumption. Observers: personality, experience, compliance, goal recording — individual try-catch, log WARN |
| `CaseStartedEventHandler` | Catch-and-log; case left STARTING forever on failure | Submit `CaseMutation.StatusChange(RUNNING)`. On failure → FAULTED |
| `WorkerScheduleEventHandler` | No attempt ID; catch-and-log | Generate attemptId, register in CaseGate, store in EventLog. Submit `CaseMutation.Evaluation` for dispatch budget check. On failure → release quiescence tracker |
| `CaseStatusChangedHandler` | Catch-and-log on cleanup paths | Submit `CaseMutation.StatusChange`. Terminal transitions trigger `cancel()` on all active attempts. Observer: label evaluation, lifecycle events |
| `CaseTimeoutEnforcer` | Directly mutates case state | Inject `CaseMutationSubmitter` SPI (from common-core). Submit `CaseMutation.Timeout` with attemptId. resilience-core depends on common-core (not runtime-core) — no dependency cycle. Serialiser validates attempt currency. If case already terminal → discard |
| `CaseContextChangedEventHandler` | Already uses serialiser for evaluations | Adapt evaluator closure to `Consumer<CaseInstance>` (receives case from serialiser instead of capturing from event). `CaseMutation.Evaluation` replaces existing `submit(caseId, Runnable, signalId)`. Settlement tracking removed from caller — serialiser handles `settlementTracker.markFullyDispatched()` internally |
| Goal-reached handler | Catch-and-log; coupled to rule dispatch | Submit through serialiser. Goal evaluation independent of rule dispatch |
| Signal apply | Races with other mutations | Submit `CaseMutation.SignalApply` with signalId. Settlement tracked in MutationResult |
| Gate resolution handlers | Cache-only lookup; miss on restart | Use `CaseInstanceLoader.require()` inside `CaseMutation.GateResolution`. Full rehydration guaranteed |

**Migration order:** `CaseContextChangedEventHandler` first (mechanical rename of existing submit call), then `WorkflowExecutionCompletedHandler` (most complex, most findings), then remaining handlers in any order.

---

## 5. Testing Strategy

### 5.1 Phase 1 test harness (prerequisite — already delivered)

- **Detached copies** (#1372) — in-memory repos return deep copies
- **EngineRestartHarness** (#1373) — JPA-backed `@QuarkusTest` with simulated restart
- **Failure-injection helpers** — repository/dispatcher decorators that throw on the Nth call

### 5.2 Serialiser tests (unit, runtime-core)

- Mutation submitted for terminal case → `Rejected`
- Completion with stale attemptId → `CompletionResult(accepted=false)`, `WORKER_COMPLETION_STALE` in EventLog
- Completion with current attemptId → `CompletionResult(accepted=true)`, handler runs
- Concurrent mutations for same case → serialised (second waits for first to drain)
- Concurrent mutations for different cases → parallel
- Handler throws from core path → case transitions to FAULTED, trackers released
- Handler throws `CaseTerminatedException` → discarded, no fault
- Transient DB exception → retry scheduled, case not faulted

### 5.3 Attempt identity tests (unit + integration)

- Dispatch generates attemptId, stored in EventLog and job data
- Worker completion carries attemptId back
- Timeout for superseded attempt → discarded
- Terminal transition cancels all active attempts via `cancel()`
- Cancel on Quartz backend interrupts the job
- Cancel on db-scheduler backend removes the execution

### 5.4 CaseInstanceLoader tests (unit + integration)

- Cache hit → returns cached, no DB call
- Cache miss → loads from DB, full rehydration, caches result
- Full rehydration: context, propagation context, pending gate, labels, types, headers, version all present
- Evict removes from cache; subsequent load hits DB

### 5.5 Restart recovery tests (integration, JPA via EngineRestartHarness)

- Start case → worker dispatched → simulate restart → case resumes, evaluation kicks
- Start case → worker completes → crash before context snapshot → restart → snapshot reflects completion (snapshot-per-mutation)
- Start case → worker dispatched → restart → stale completion after restart → discarded (attempt reconstructed from EventLog)
- PropagationContext survives restart
- Recovery scan bounded by batch size
- Recovery scan batch timeout → warning logged, async retry scheduled

### 5.6 Handler failure tests (integration, failure injection)

- WorkflowExecutionCompletedHandler core path throws → case FAULTED, settlement tracker released, quiescence tracker released
- WorkflowExecutionCompletedHandler observer throws → case NOT faulted, completion still applied, warning logged
- CaseStartedEventHandler throws → case FAULTED (not stuck in STARTING forever)
- WorkerScheduleEventHandler throws → quiescence tracker released, case evaluates for retry

### 5.7 Existing test impact

The widened serialiser changes the entry point for every handler. Existing tests that call handlers directly will either route through the serialiser (integration tests) or call the handler's `Consumer<CaseInstance>` directly (unit tests that test handler logic, not serialisation). The existing 1,700+ runtime tests should continue passing — the serialiser is structurally transparent to handlers that were already running inside it.

---

## 6. Decisions

| ID | Decision | Exploration |
|----|----------|-------------|
| D1 | Widen CaseEvaluationSerializer for all per-case mutations | quick |
| D2 | Sealed CaseMutation + MutationResult interfaces | quick |
| D3 | CaseInstanceLoader with full rehydration in runtime-core | quick |
| D4 | UUID attemptId at dispatch, tracked in CaseGate and EventLog | quick |
| D5 | CaseRecoveryParticipant via StartupRecoveryParticipant SPI at @Priority(50) | quick |
| D6 | cancel(caseId, bindingName, attemptId) on WorkerExecutionManager | quick |
| D7 | Single-node scope boundary, explicit multi-node migration paths | quick |
| D8 | Three-tier error taxonomy: terminal race / transient / permanent | quick |
| D9 | Mutable CaseInstance, structural enforcement via serialiser | quick |

Decision rationale is captured in this spec (D1–D9 above) and in the parent audit PLAN at `.notes/reviews/2026-11-28-engine-audit/PLAN.md`.

---

## 7. Findings Addressed

| Finding | Description | Mechanism |
|---------|-------------|-----------|
| LIFE-F2, F3, F6 | Handler failures logged, not handled | D8 error taxonomy, serialiser faults case |
| LIFE-F7, F8, F19, F22 | Concurrent mutations, unguarded state | D1 widened serialiser |
| LIFE-F9, F10, F11, F13 | Partial case loading, no rehydration | D3 CaseInstanceLoader |
| CORE-F3, F9, F14, F16 | Event dispatch failures, concurrent state | D1, D8 |
| EXEC-R5-06, R5-08, R5-13, R5-18, R5-19 | Worker execution failures, stale completions | D4, D6, D8 |
| EXEC-R5-01, R5-02, R5-03, R5-05, R5-11 | Restart recovery, partial loading | D3, D5 |
| SURF-F1, F10, F14 | Terminal state overwrite, timeout mutation | D1, D6 |
| PERS-F2, F4, F13 | Persistence gaps, stale snapshots | D3, §3.7 snapshot durability |
| ROUT-R-01, R-16 | Routing after handler failure | D8 |
| INTG-F7 | External execution cancellation | D6 |

---

## References

- `runtime-core/src/main/java/io/casehub/engine/runtime/engine/CaseEvaluationSerializer.java` — existing serialiser
- `common-core/src/main/java/io/casehub/engine/common/spi/scheduler/WorkerExecutionManager.java` — cancel() addition
- `runtime-core/src/main/java/io/casehub/engine/runtime/engine/handler/WorkflowExecutionCompletedHandler.java` — primary migration target
- `common-core/src/main/java/io/casehub/engine/common/internal/model/CaseInstance.java` — mutable model, trySetTerminalState
- `api/src/main/java/io/casehub/api/model/CaseStatus.java` — state machine, terminal statuses
- `common-core/src/main/java/io/casehub/engine/common/internal/executor/RetryOrchestrator.java` — retry integration
- `.notes/reviews/2026-11-28-engine-audit/PLAN.md` — robustness audit findings and root cause analysis
- `docs/protocols/casehub/virtual-thread-handler-convention.md` — PP-20260723-c4c1cf: handler convention
- casehubio/engine#1386 — issue body with finding references
- casehubio/engine#1379 — Phase 2 epic
- casehubio/engine#1371 — Phase 1 epic (prerequisite, complete)
- casehubio/engine#1373 — EngineRestartHarness (prerequisite, complete)
