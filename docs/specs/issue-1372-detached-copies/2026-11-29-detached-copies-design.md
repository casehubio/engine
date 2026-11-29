# In-memory repositories return detached copies

**Issue:** #1372 (Phase 1, item 1.1)
**Date:** 2026-11-29
**Status:** Approved

## Problem

In-memory repositories (`InMemoryCaseInstanceRepository`, plan-item and queue
stores) hand back live objects. A field that is never persisted, or an instance
that is never rehydrated, still "works" in tests because callers mutate the
same object the store holds. This is the single reason cause C (no single way
to load a case) is invisible to the existing 1,700+ test suite.

## Design

### Copy mechanism: `deepCopy()` methods

Each mutable model gets a `deepCopy()` method. Chosen over Jackson round-trip
(CaseInstance has a `ReentrantLock` that cannot be serialized, and `CaseContext`
is an interface that cannot be deserialized without type info) and over
reflection-based utilities (fragile for the same reasons).

### Models

**`CaseInstance.deepCopy()`** — the complex one:
- Scalar/immutable fields: direct copy (`id`, `tenancyId`, `uuid`, `version`,
  `waitingForWorkId`, `parentPlanItemId`, `parentCaseId`, `actorId`, `state`,
  `createdAt`)
- `stateLock`: fresh `ReentrantLock()` per copy (not shared)
- `contextSnapshot`: `JsonNode.deepCopy()`
- `labels`, `types`: `new HashSet<>(original)`
- `exchangeHeaders`: `new HashMap<>(original)` (values are assumed immutable
  — String, Number, Boolean)
- `caseContext`, `propagationContext`, `caseMetaModel`, `pendingActionGate`:
  shared references. These are set-not-mutated — callers replace them, they
  do not mutate internal state. Reference sharing is safe for the read path.
  If Phase 3 reveals mutation, add deepCopy to those types then.

**`CaseQueueEntry.deepCopy()`** — shallow field copy. All fields are
immutable types (UUID, String, Instant, enum).

**`SubCaseGroup.deepCopy()`** — shallow field copy plus
`new HashSet<>(childCaseIds)` for the mutable set.

**`PlanItemRecord`** — Java record, already immutable. The only mutable
field is `JsonNode activationContext`; copied in the store's read path
via `activationContext.deepCopy()`.

### Repository/store changes

Each in-memory implementation wraps reads and writes:

| Operation | Before | After |
|-----------|--------|-------|
| **save/update** (write) | `store.put(key, instance)` | `store.put(key, instance.deepCopy())` |
| **find/get/query** (read) | `return store.get(key)` | `return store.get(key).deepCopy()` |

Applies to:
- `InMemoryCaseInstanceRepository` — save, update, findByUuid, findByStatus,
  findAll, findByNamespaceAndName, query
- `InMemoryCaseQueueEntryStore` — save, upsertByCaseAndView, findById,
  findByCaseAndView, findByView, findByCaseId, claimIfPending
- `InMemorySubCaseGroupRepository` — getOrCreate, registerChild,
  incrementCompleted, incrementRejected, markPolicyTriggered,
  findByChildCaseId, findAllByParentCaseId
- `InMemoryPlanItemStore` — findByCaseId, findDelegated,
  findDelegatedCrossTenant, findAllDelegated (read path only; save already
  constructs records from request objects)

### Contract test additions

Each existing contract test gets two new assertions:
1. `findByX(id) != findByX(id)` — identity inequality (not the same object)
2. Mutation of a returned object does not affect a subsequent read

### Test failure handling

Run the full suite after the change. For each newly-failing test:
1. Confirm the failure is caused by live-object identity reliance
2. Add `@Disabled("Phase 3: requires rehydration fix")`
3. The count of disabled tests IS the Phase 3 worklist

### What does NOT change

- SPI interfaces (`CaseInstanceRepository`, `PlanItemStore`, etc.)
- JPA implementations (they already return detached entities)
- Any production code outside the in-memory implementations
- The `CaseInstanceCache` — it is a cache, not a repository; live objects
  are correct there (Phase 2 addresses cache coherence separately)

## Decisions

### D1: Copy mechanism

**Choice:** `deepCopy()` methods on each model
**Alternatives:**
- Jackson round-trip — blocked by ReentrantLock and CaseContext interface
- Reflection/SerializationUtils — fragile for the same reasons
**Rationale:** Explicit, fast, handles special cases correctly
**Trade-offs:** Must maintain when fields change
**Exploration:** quick

### D2: Test failure handling

**Choice:** `@Disabled` with Phase 3 reference
**Alternatives:**
- Fix all failures in this issue — balloons scope from M to L/XL
- Configurable mode flag — hides the gap in the default test path
**Rationale:** Keeps main green while making the problem visible and
catalogued. The disabled tests ARE the Phase 3 worklist.
**Trade-offs:** Temporarily disabled tests; Phase 3 must re-enable them
**Exploration:** quick

## References

- `InMemoryCaseInstanceRepository` — engine-support-core
- `CaseInstance` — common-core
- `InMemoryPlanItemStore`, `InMemoryCaseQueueEntryStore` — engine-support-core
- `InMemorySubCaseGroupRepository` — engine-support-core
- PLAN.md §Phase 1, item 1.1 — cause C analysis
