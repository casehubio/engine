# Eviction and Queue Labels — Design Spec

**Issue:** casehubio/engine#1397
**Parent:** #1380 (Phase 3 — Survive a restart)
**Items:** 3.7 (eviction) + 3.8 (queue labels)
**Findings:** LIFE-F14; CORE-F4, F10; IMPR-F16; ROUT-R-16; PLAN-21; INTG-F4, F6, F14, F16

## 1. Problem Statement

Two groups of per-case state are never cleaned up on terminal:

**Eviction:** Six stores leak memory indefinitely. CaseInstanceCache, CaseEvaluationSerializer gates, ExecutionSnapshotStore, PlanVersionStore, SelectionContextStore, and CaseCompletionTracker are never evicted when a case reaches COMPLETED, FAULTED, or CANCELLED. Under steady throughput this is a monotonic heap growth path to OOM.

**Queue labels:** The label evaluation pipeline has four structural defects. The evaluator writes back a full CaseInstance (overwriting concurrent state/context changes). It evaluates rules against the event's stale snapshot rather than fresh instance state. The reconciler discards view events when labels are unchanged and aborts startup on failure. Queue entries for terminal cases are never deleted.

## 2. Eviction Architecture

### 2.1 Module-boundary dispatch (D6)

Eviction follows module boundaries, not a single mechanism:

| Module | Mechanism | Why |
|---|---|---|
| runtime-core | TerminalCleanupCoordinator (direct injection) | Coordinator lives in runtime-core |
| planning-core | CDI/Spring event subscription | Cannot be injected into runtime-core (peer module) |
| engine-support-core | CaseLabelEvaluator or local component | runtime-core cannot depend on engine-support-core |

This matches the existing platform pattern: `CaseEvictionHandler` in planning-core already evicts `BlackboardRegistry` via CDI event. No new patterns are introduced.

### 2.2 New stores in TerminalCleanupCoordinator (D1)

Add five stores to `TerminalCleanupCoordinator.cleanup()` via `safeRun()`:

```
safeRun("caseEvaluationSerializer", caseId, () -> caseEvaluationSerializer.evict(caseId));
safeRun("selectionContextStore", caseId, () -> selectionContextStore.evictByCase(caseId));
safeRun("executionSnapshotStore", caseId, () -> executionSnapshotStore.evict(caseId));
safeRun("planVersionStore", caseId, () -> planVersionStore.evict(caseId));
safeRun("caseCompletionTracker", caseId, () -> caseCompletionTracker.remove(caseId));
```

**Ordering:** `caseEvaluationSerializer.evict()` should run early — it gates further mutations and cascades to `loader.evict()` → `cache.remove()`. Place it before the existing channel/grant/scheduler cleanup.

**CaseCompletionTracker.remove()** runs after `complete()`/`completeExceptionally()` (which is already the first safeRun step). The completed future reference stays in the map permanently without this.

### 2.3 CaseEvaluationSerializer.evict() bug fix (D1)

The current `evict()` method returns as a no-op when no gate exists for the caseId. But a CaseInstance can be in the cache (loaded by `CaseInstanceLoader`) without ever having a gate created in the serializer. Fix: when no gate exists, call `loader.evict(caseId)` before returning.

```java
public void evict(UUID caseId) {
    lifecycleLock.lock();
    try {
        CaseGate gate = gates.get(caseId);
        if (gate == null) {
            if (loader != null) {
                loader.evict(caseId);
            }
            return;
        }
        // ... existing gate-exists logic unchanged
    } finally {
        lifecycleLock.unlock();
    }
}
```

### 2.4 SelectionContextStore.evictByCase (D1)

Add a new method. The store's map is keyed by `caseId:workerName`:

```java
public void evictByCase(UUID caseId) {
    String prefix = caseId + ":";
    contexts.keySet().removeIf(key -> key.startsWith(prefix));
}
```

### 2.5 Wiring updates

**TerminalCleanupCoordinator** gains five constructor parameters:
- `CaseEvaluationSerializer caseEvaluationSerializer`
- `SelectionContextStore selectionContextStore`
- `ExecutionSnapshotStore executionSnapshotStore`
- `PlanVersionStore planVersionStore`

(CaseCompletionTracker is already a dependency — just needs `remove()` called after `complete()`.)

**Bean producers** in both Quarkus (`RuntimeBeans`) and Spring (`RuntimeManualConfig`) must supply the new parameters.

## 3. Queue Label Fixes

### 3.1 Narrow updateLabels SPI method (D2)

Add to `CaseInstanceRepository`:

```java
default void updateLabels(UUID caseId, String tenancyId, Set<String> labels) {
    // Default delegates to full update for backward compatibility
    findByUuid(caseId, tenancyId).ifPresent(instance -> {
        instance.setLabels(labels);
        update(instance, tenancyId);
    });
}
```

**JPA implementation:** Focused SQL update — `UPDATE case_instance SET labels = ? WHERE uuid = ? AND tenancy_id = ?`.

**In-memory implementation:** Sets labels on the cached instance (the live reference).

**DataStore implementation (#1398):** Narrow update on the entity.

Both `CaseLabelEvaluator` and `CaseLabelReconciler` switch from `caseInstanceRepository.update(instance, tenancyId)` to `caseInstanceRepository.updateLabels(caseId, tenancyId, labels)`.

### 3.2 Evaluate against instance context (D3)

In `CaseLabelEvaluator.onCaseLifecycle`:

**Terminal path (event-driven, outside serializer):** Load the instance via `caseInstanceRepository.findByUuid()`. Check the **instance's actual state** for terminal — not the event's `caseStatus()`. If terminal, clear labels via `updateLabels`, forward view events, call `deleteByCaseId`, return.

**Non-terminal path (via CaseMutationSubmitter):** Submit a `CaseMutation.Evaluation`. The serializer loads the instance via `loader.require()` and passes it to the evaluator's lambda. Evaluate rules against `instance.getCaseContext().layer(ContextLayer.WORKING).asJsonNode()`. Call `updateLabels` with the computed labels.

The terminal check must be the first check after loading — before any rule evaluation or label modification.

### 3.3 Route through CaseMutationSubmitter (D7)

Replace the `caseLocks` ConcurrentHashMap with per-case serialization through the platform's `CaseMutationSubmitter`:

**Non-terminal events:** The evaluator submits a `CaseMutation.Evaluation` to `CaseMutationSubmitter`. The serializer ensures per-case ordering and provides the loaded CaseInstance from its own context (no extra `findByUuid` call needed in the evaluator's lambda).

**Terminal events:** Remain event-driven, outside the serializer gate. The serializer's `preValidate` rejects non-StatusChange mutations for terminal cases, so terminal label clearing runs idempotently in the event handler. The terminal path: check loaded instance state → clear labels → `updateLabels` → forward view events → `deleteByCaseId` → return.

**Reconciler:** Each case in the reconcile loop submits a `CaseMutation.Evaluation` instead of calling `update()` directly. This serializes reconcile writes with evaluator writes for the same case.

**CaseLabelEvaluator constructor changes:**
- Add: `CaseMutationSubmitter caseMutationSubmitter`
- Add: `CaseQueueEntryStore caseQueueEntryStore` (D5)
- Remove: `caseLocks` ConcurrentHashMap (replaced by serializer)

### 3.4 Queue entry terminal cleanup (D5)

In the evaluator's terminal branch, after clearing labels and forwarding view events:

```java
caseQueueEntryStore.deleteByCaseId(caseId);
```

This is the guaranteed cleanup path. View REMOVED events handle incremental cleanup during active label changes, but `deleteByCaseId` catches entries that the event chain misses: entries in views that no longer exist, escalated entries targeting unknown views, entries orphaned by crashes.

CLAIMED entries are safe to delete at this point because the TerminalCleanupCoordinator has already run `workerGrantOrchestrator.revokeForCase()` and `workerExecutionManager.cancel()` before the lifecycle event reaches the evaluator.

### 3.5 Reconciler robustness (D4)

Three fixes in `CaseLabelReconciler`:

1. **Forward view events when labels unchanged.** Line 154 already calls `views.evaluateAndTrack()` and returns events — the return value is discarded. Capture and forward to `queueEventConsumer`.

2. **Per-case failure isolation.** Wrap each `reconcileCase` call in try/catch — log the caseId and exception, continue to the next case.

3. **Startup ordering.** Use `ApplicationReadyEvent` (Spring) instead of `@PostConstruct`. For Quarkus, the existing `@Priority(200)` on `StartupEvent` is acceptable since `CaseYamlRegistrar` also runs at priority 200 via `StartupEvent` — but confirm ordering by testing. If ordering is not guaranteed at the same priority, bump to 210.

## 4. Separate Issue: Optimistic Versioning

File a new issue for adding `@Version` optimistic locking to `CaseInstance` / `CaseInstanceEntity`. This is complementary to the narrow write — it catches concurrent full-update races from callers that legitimately need to write multiple fields. Not in scope for this issue.

## 5. Test Strategy

### Eviction tests
- Verify `CaseInstanceCache.get()` returns null after terminal cleanup
- Verify `CaseEvaluationSerializer.evict()` works with no gate (the bug fix path)
- Verify `SelectionContextStore.evictByCase()` removes all entries for a case
- Verify `ExecutionSnapshotStore.evict()` is called on terminal (mock or verify)
- Verify `PlanVersionStore.evict()` is called on terminal

### Queue label tests
- Verify `updateLabels` persists only labels (JPA: assert state/context unchanged after label update)
- Verify label evaluation uses instance context, not event snapshot (supply different values, assert instance wins)
- Verify late non-terminal event after terminal is ignored (instance state check)
- Verify reconciler forwards view events when labels unchanged
- Verify reconciler continues after single-case failure
- Verify `deleteByCaseId` is called on terminal (assert no entries remain)

## References

- LIFE-F14: `01-lifecycle-handlers.md` — per-case state never evicted
- CORE-F4: `05-common-core.md` — CaseInstanceCache no eviction, store evict() uncalled
- CORE-F10: `05-common-core.md` — InMemoryExecutionSnapshotStore defects
- IMPR-F16: `04-improvement-stigmergy.md` — per-case improvement state never evicted
- ROUT-R-16: `03-routing-coordination.md` — SelectionContextStore no evict-by-case
- INTG-F4: `09-integration-support.md` — CaseLabelEvaluator stale full-instance write
- INTG-F6: `09-integration-support.md` — labels from event snapshot, unordered
- INTG-F14: `09-integration-support.md` — reconciler discards events, aborts startup
- INTG-F16: `09-integration-support.md` — queue entry lifecycle holes
- `TerminalCleanupCoordinator.java` — runtime-core cleanup orchestrator
- `CaseEvaluationSerializer.java` — per-case mutation gate
- `CaseLabelEvaluator.java` — label evaluation handler
- `CaseLabelReconciler.java` — startup reconciliation
- `CaseQueueEntryManager.java` — queue entry lifecycle
- `CaseInstanceRepository.java` — SPI for instance persistence
- `SelectionContextStore.java` — routing selection context
- `CaseMutationSubmitter` — per-case serialization SPI
