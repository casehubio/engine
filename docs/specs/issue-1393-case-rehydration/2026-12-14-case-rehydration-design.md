# Case Rehydration Design

**Issue:** casehubio/engine#1393 (parent: #1380 Phase 3)
**Date:** 2026-12-14
**Scope:** Items 3.1+3.2+3.3 — CaseInstanceLoader completion, PropagationContext restoration, context durability verification
**Prerequisite:** #1386 (Core serialisation architecture) — delivered CaseInstanceMapper, CaseInstanceLoader skeleton, PropagationContext column, snapshot-per-mutation, CaseRecoveryParticipant

---

## 1. Problem Statement

After #1386, the engine has a `CaseInstanceLoader` with a stub `rehydrate()` method, a shared `CaseInstanceMapper` that stores raw JSON for context and PropagationContext, and snapshot-per-mutation durability. But seven code paths still bypass the loader, each restoring a different subset of CaseInstance state. After a JPA restart:

- Workers NPE on null `PropagationContext` (EXEC-R5-01)
- Human decisions are discarded when the cache is cold (LIFE-F11)
- Unfault poisons the cache with a context-less instance (EXEC-R5-11)
- Work-adapter NPEs on null `CaseContext` (SURF-F2)
- PropagationContext child budget extends on every restore (DSL-F-13)
- `reachedGoalNames` is empty, causing goals to re-fire

This design completes the loader, migrates all callers, fixes PropagationContext budget derivation, and verifies context durability.

---

## 2. Architecture Overview

Three interlocking changes:

### 2.1 CaseInstanceLoader completion (3.1)

The loader becomes `@ApplicationScoped` with full rehydration: context recovery (dual-path), PropagationContext deserialization, and reachedGoalNames reconstruction. A `CaseInstanceLoader` SPI interface in `common-core/spi/` enables cross-module injection. All seven bypass callers migrate to the loader. After migration, only two things write to the cache: the loader on cache miss, and `CaseHubReactor.buildInstance()` on creation.

### 2.2 PropagationContext restoration (3.2)

`rehydrate()` deserializes `rawPropagationContextJson` → `PropagationContext` via `PropagationContext.fromStorage()`. `createChild()` is fixed to derive child budget from the persisted `deadline` (absolute truth) instead of `remainingBudget - elapsed` (drifts on restore).

### 2.3 Context durability verification (3.3)

Snapshot-per-mutation (#1386) should already capture `_diagnostics` and binding `contextWrite` since both run inside the serialiser. This design adds verification tests. `reachedGoalNames` is NOT part of `CaseContext` and must be reconstructed from `GOAL_REACHED` events in the EventLog during `rehydrate()`.

---

## 3. Detailed Component Design

### 3.1 CaseInstanceLoader SPI

**Placement:** `common-core/spi/`

```java
public interface CaseInstanceLoader {
    CaseInstance load(UUID caseId, String tenancyId);
    CaseInstance require(UUID caseId, String tenancyId);
    void evict(UUID caseId);
}
```

This follows the existing common-core SPI pattern (`CaseMutationSubmitter`, `WorkerExecutionRecoveryService`). Work-adapter and resilience-core inject this interface; `runtime-core` provides the implementation.

### 3.2 CaseInstanceLoader implementation

**Placement:** `runtime-core/engine/loader/`

The existing `CaseInstanceLoader` class becomes the implementation of the SPI, promoted to `@ApplicationScoped`:

```java
@ApplicationScoped
public class CaseInstanceLoaderImpl implements CaseInstanceLoader {
    @Inject CaseInstanceRepository repository;
    @Inject CaseInstanceCache cache;
    @Inject CaseDefinitionRegistry definitionRegistry;
    @Inject CaseContextRecoveryStrategy recoveryStrategy;
    @Inject StrategyResolver strategyResolver;
    @Inject EventLogRepository eventLogRepository;
}
```

**`load(UUID, String)` with atomicity:**

```
load(caseId, tenancyId):
  1. cached = cache.get(caseId)
  2. if cached != null → return cached
  3. instance = repository.findByUuid(caseId, tenancyId).orElse(null)
  4. if instance == null → return null
  5. rehydrate(instance)
  6. cache.computeIfAbsent(caseId, instance)  // atomic put-if-absent
  7. return cache.get(caseId)  // return whichever won the race
```

`CaseInstanceCache` SPI gains `computeIfAbsent(UUID, CaseInstance)` — returns the existing instance if one was cached between steps 2 and 6, or caches and returns the new one. `CaseInstanceCacheImpl` delegates to `ConcurrentHashMap.putIfAbsent()`.

**`rehydrate(CaseInstance)` performs three steps:**

**Step 1 — Restore CaseContext (dual-path):**

```
rehydrate.context(instance):
  1. metaModel = instance.getCaseMetaModel()
  2. if metaModel == null → LOG.warn, skip context recovery
  3. definition = definitionRegistry.getCaseDefinition(metaModel)
  4. factoryName = definition?.getContextStoreFactory()
  5. if factoryName != null:
     a. factory = strategyResolver.resolve(CaseContextStoreFactory.class, factoryName)
     b. if factory != null && factory.isDurable():
        context = CaseContextImpl.loadFromStore(factory, instance.getUuid())
        instance.setCaseContext(context)
        return
  6. // Fallback: snapshot recovery
  7. context = recoveryStrategy.recover(instance)
  8. instance.setCaseContext(context)
```

This is the same logic currently in `DefaultWorkerExecutionRecoveryService.loadOrRestoreCaseInstance()`, moved to its authoritative location.

**Step 2 — Restore PropagationContext:**

```
rehydrate.propagationContext(instance):
  1. json = instance.getRawPropagationContextJson()
  2. if json == null → return (no propagation context was persisted)
  3. node = objectMapper.readTree(json)
  4. traceId = node.get("traceId").asText()
  5. deadline = node.has("deadline") ? Instant.parse(node.get("deadline").asText()) : null
  6. remainingBudget = node.has("remainingBudget")
       ? Duration.parse(node.get("remainingBudget").asText()) : null
  7. attributes = deserializeMap(node.get("inheritedAttributes"))
  8. propagationContext = PropagationContext.fromStorage(traceId, attributes, deadline, remainingBudget)
  9. instance.setPropagationContext(propagationContext)
```

**Step 3 — Restore reachedGoalNames:**

```
rehydrate.reachedGoalNames(instance):
  1. goalEvents = eventLogRepository.findByCaseIdAndType(instance.getUuid(), GOAL_REACHED)
  2. for each event:
     a. goalName = event.getMetadata().get("goalName").asText()
     b. instance.addReachedGoalName(goalName)
```

Requires `EventLogRepository.findByCaseIdAndType(UUID, CaseHubEventType)` — if this method doesn't exist, it can be added to the SPI (simple query by caseId + eventType), or implemented as a filter over `findByCaseId()`.

### 3.3 Caller migration

Seven code paths migrate to the loader:

**DefaultWorkerExecutionRecoveryService.loadOrRestoreCaseInstance(UUID):**

The method body is replaced with:

```java
@Override
public CaseInstance loadOrRestoreCaseInstance(UUID caseId) {
    String tenancyId = currentPrincipal.tenancyId();
    return loader.require(caseId, tenancyId);
}
```

The `resolveFactory` logic and direct cache/repository access are removed. The `CaseContextStoreFactory`, `StrategyResolver`, and `CaseDefinitionRegistry` injections are removed from this class — they now live in the loader.

Callers of `loadOrRestoreCaseInstance` continue to work unchanged. The method can be deprecated and inlined over time, but the SPI change is not required in this issue.

**CaseRecoveryService.unfault(UUID):**

Replace `crossTenantRepository.findByUuid(caseId)` with `loader.require(caseId, tenancyId)`. The case is fully rehydrated before the state transition. Remove the direct `caseInstanceCache.put()`.

**PlanItemCompletionApplier:**

Replace `caseInstanceRepository.findByUuid(caseId)` (cross-tenant) with `loader.require(caseId, tenancyId)`. Tenancy is available from the WorkItem's tenant context.

**WorkItemLifecycleAdapter:**

Same migration as PlanItemCompletionApplier.

**DeadLetterReplayService:**

Replace `caseInstanceRepository.findByUuid(caseId)` with `loader.load(caseId, tenancyId)` (nullable — DLQ replay for a deleted case should skip, not throw).

**QhorusMessageSignalBridge:**

Replace `caseInstanceRepository.findByUuid(caseId)` with `loader.require(caseId, tenancyId)`.

**CaseHubReactor.requireInstance(UUID):**

Replace cache-only lookup with `loader.require(caseId, tenancyId)`. Tenancy from `CurrentPrincipal`. After restart, signals and cancel requests hit DB fallback instead of throwing "Case instance not found."

### 3.4 PropagationContext budget fix (DSL-F-13)

**File:** `api/src/main/java/io/casehub/api/context/PropagationContext.java`

**Current (buggy):**

```java
public PropagationContext createChild(Map<String, String> additionalAttributes) {
    // ...
    if (this.remainingBudget != null) {
        Duration elapsed = Duration.between(this.createdAt, Instant.now());
        Duration remaining = this.remainingBudget.minus(elapsed);
        // ...
    }
}
```

After `fromStorage()`, `createdAt` is `Instant.now()`, so `elapsed ≈ 0` and the full `remainingBudget` is available again.

**Fixed:**

```java
public PropagationContext createChild(Map<String, String> additionalAttributes) {
    Map<String, String> childAttrs = new HashMap<>(this.inheritedAttributes);
    childAttrs.putAll(additionalAttributes);

    Duration childBudget = null;
    Instant childDeadline = null;
    if (this.deadline != null) {
        Duration remaining = Duration.between(Instant.now(), this.deadline);
        childBudget = remaining.isNegative() ? Duration.ZERO : remaining;
        childDeadline = childBudget.isZero() ? Instant.now() : Instant.now().plus(childBudget);
    }

    return new PropagationContext(this.traceId, childAttrs, childDeadline, childBudget);
}
```

The key change: derive from `deadline` (absolute, persisted) instead of `remainingBudget - (now - createdAt)` (relative, drifts on restore). `deadline` is set at root creation and never recalculated. The `createdAt` field becomes unused by `createChild()` — it remains for diagnostics.

The no-argument `createChild()` delegates unchanged.

### 3.5 Context durability verification

**Hypothesis:** #1386's snapshot-per-mutation already captures `_diagnostics` and binding `contextWrite` because both execute inside the serialiser's `CaseMutation.Completion` and `CaseMutation.Evaluation` handlers respectively.

**Verification approach:** Integration tests that:
1. Start a case with a binding that has `contextWrite` configured
2. Worker completes → binding fires → `contextWrite` applied
3. Simulate restart
4. Assert the contextWrite values survive in the restored context

Same pattern for `_diagnostics`:
1. Start a case → worker returns with diagnostic metadata
2. `_diagnostics.bindingName.xxx` is written to context
3. Simulate restart
4. Assert `_diagnostics` values survive

If verification reveals a gap, the fix is localised: ensure the write happens before the snapshot call in the serialiser's drain loop.

**reachedGoalNames** is handled in `rehydrate()` (Section 3.2, Step 3).

---

## 4. SPI Changes

| Module | Change | Breaking |
|--------|--------|----------|
| `common-core/spi/` | New `CaseInstanceLoader` interface (`load`, `require`, `evict`) | No — new interface |
| `common-core/spi/cache/CaseInstanceCache` | Add `computeIfAbsent(UUID, CaseInstance)` with default method | No — default method |

No schema migrations. The `propagation_context` column was added in #1386. No new event types.

---

## 5. Findings Addressed

| Finding | Description | Mechanism |
|---------|-------------|-----------|
| EXEC-R5-01 | Every worker on a restored case hits NPE (null PropagationContext) | rehydrate() restores PropagationContext from persisted JSON |
| EXEC-R5-05 | Qhorus DECLINE/FAILURE uses context-less CaseInstance | QhorusMessageSignalBridge migrated to loader |
| EXEC-R5-11 | unfault poisons cache with context-less instance | CaseRecoveryService.unfault migrated to loader |
| LIFE-F9 | Restart recovery restores stale context | Verified by snapshot-per-mutation (#1386) + rehydrate() |
| LIFE-F10 | Restored instances incomplete, poison cache, duplicated | loader.computeIfAbsent prevents duplicates; full rehydration |
| LIFE-F11 | Post-restart lookups cache-only, human decisions discarded | CaseHubReactor.requireInstance migrated to loader with DB fallback |
| SURF-F2 | Work-adapter uses context-less CaseInstance | PlanItemCompletionApplier, WorkItemLifecycleAdapter migrated to loader |
| SURF-F14 | Timeout enforcement — restored cases have no budget | PropagationContext restored by loader |
| PERS-F2 | unfault wipes labels, types, headers, pending gate | Shared CaseInstanceMapper (#1386) + loader rehydration |
| PERS-F4 | Context snapshot only on status transitions | Snapshot-per-mutation (#1386), verified in this issue |
| PERS-F6 | Spring JPA parity — update skips contextSnapshot | Shared CaseInstanceMapper (#1386) |
| PERS-F18 | PendingActionGateMapper loses gates on (de)serialisation | CaseInstanceMapper restores pendingActionGate |
| PERS-F19 | No optimistic locking; updateStateAndAppendEvent persists subset | CaseInstanceMapper restores all fields |
| DSL-F-13 | PropagationContext child budget exceeds parent deadline | createChild() derives from deadline, not remainingBudget+createdAt |

---

## 6. Testing Strategy

### 6.1 Unit tests (runtime-core)

- `CaseInstanceLoader.load()` — cache hit returns cached, no DB call
- `CaseInstanceLoader.load()` — cache miss loads from DB, full rehydration, caches result
- `CaseInstanceLoader.load()` — concurrent loads for same caseId → computeIfAbsent prevents double-load
- `rehydrate()` — contextSnapshot deserialized to CaseContext via snapshot recovery
- `rehydrate()` — durable store factory resolved and used when configured
- `rehydrate()` — null definition → falls back to snapshot recovery with WARN
- `rehydrate()` — rawPropagationContextJson deserialized to PropagationContext
- `rehydrate()` — null rawPropagationContextJson → null propagationContext, no crash
- `rehydrate()` — reachedGoalNames reconstructed from GOAL_REACHED events
- `PropagationContext.createChild()` — budget derived from deadline after fromStorage()
- `PropagationContext.createChild()` — restored at T0+9 of 10min budget → child gets ~1min, not ~10min

### 6.2 Integration tests (EngineRestartHarness, JPA)

- Start case → worker dispatched → restart → `loader.require()` returns fully rehydrated instance (context, propagationContext, labels, types, pendingActionGate, reachedGoalNames all present)
- Start case → worker completes → restart → context snapshot reflects the completion
- Start case with budget → restart → `createChild()` gives correct remaining budget
- Start case → goal reached → restart → goal not re-fired (reachedGoalNames dedup survives)
- Unfault after restart → case has full context (R5-11 regression)
- Human task completion after restart → no NPE (SURF-F2 regression)
- Signal after restart → loader falls back to DB, signal processed (LIFE-F11 regression)
- contextWrite values survive restart (3.3 verification)
- _diagnostics values survive restart (3.3 verification)

### 6.3 Caller migration verification

Each migrated caller has at least one test confirming it works against JPA after a cache miss. The EngineRestartHarness provides this naturally since the cache is cold after simulated restart.

---

## 7. Decisions

| ID | Decision | Exploration |
|----|----------|-------------|
| D1 | Reconstruct reachedGoalNames from GOAL_REACHED EventLog entries during rehydrate() | quick |
| D2 | Dual-path context recovery preserved — durable store factory first, snapshot fallback | quick |

---

## References

- `runtime-core/src/main/java/io/casehub/engine/runtime/engine/loader/CaseInstanceLoader.java` — current loader skeleton
- `persistence-jpa-common/src/main/java/io/casehub/persistence/jpa/CaseInstanceMapper.java` — shared entity-to-model mapper
- `api/src/main/java/io/casehub/api/context/PropagationContext.java` — budget derivation bug
- `runtime/src/main/java/io/casehub/engine/runtime/engine/recovery/DefaultWorkerExecutionRecoveryService.java` — loadOrRestoreCaseInstance to be replaced
- `runtime-core/src/main/java/io/casehub/engine/runtime/recovery/CaseRecoveryService.java` — unfault migration
- `work-adapter/src/main/java/io/casehub/work/engine/PlanItemCompletionApplier.java` — work-adapter migration
- `resilience-core/src/main/java/io/casehub/engine/resilience/deadletter/DeadLetterReplayService.java` — DLQ migration
- `runtime/src/main/java/io/casehub/engine/runtime/bridge/QhorusMessageSignalBridge.java` — bridge migration
- `runtime/src/main/java/io/casehub/engine/runtime/engine/CaseHubReactor.java` — requireInstance migration
- `docs/specs/issue-1386-core-serialisation-architecture/2026-11-30-core-serialisation-architecture-design.md` — parent design
- `.notes/reviews/2026-11-28-engine-audit/01-lifecycle-handlers.md` — LIFE findings
- `.notes/reviews/2026-11-28-engine-audit/02-worker-execution-runtime.md` — EXEC findings
- `.notes/reviews/2026-11-28-engine-audit/08-persistence-schedulers-ledger.md` — PERS findings
- `.notes/reviews/2026-11-28-engine-audit/10-rest-workadapter-resilience.md` — SURF findings
- `.notes/reviews/2026-11-28-engine-audit/06-api-model-dsl.md` — DSL-F-13
- casehubio/engine#1380 — Phase 3 epic
- casehubio/engine#1386 — Core serialisation architecture (prerequisite)
- casehubio/engine#1392 — Signal and goal loop semantics (reachedGoalNames)
