# Plan Model Durability — Design Spec

**Issue:** #1395  
**Parent:** #1380 (Phase 3 — Survive a restart)  
**Findings:** PLAN-11, PERS-F9, SURF-F7  
**Predecessors:** #1390 (PlanItemTransitionService), #1393 (CaseInstanceLoader), #1394 (startup recovery)

## Problem

After a JVM restart under JPA, the plan model is empty. Compounds, their
children, the completion index, adaptation state, and most PlanItem fields
are lost. The consequences:

- **Hydration race (PLAN-11).** `getOrCreate()` installs an empty CaseEntry
  via `computeIfAbsent`. If a context-change triggers `select()` before any
  completion calls `get()`, the empty entry wins and hydration never runs.
  Human-task completions are dropped as "not found"; bindings are
  re-dispatched as duplicates.

- **Entity under-persistence (PERS-F9).** `PlanItemEntity` is missing 7
  fields: `planItemType`, `parentCompoundId`, `completionSemantics`,
  `dispatchMode`, `planningStrategy`, `repeatable`, `variantId`. The JPA
  store hardcodes `PlanItemType.PRIMITIVE` on read. Compound structure is
  unrecoverable.

- **Restorer scope (SURF-F7).** `PlanItemRestorer.restore()` has inverted
  target construction: `HUMAN_TASK` calls `buildJudgmentTarget()` (incorrect
  — returns `JudgmentTarget`) and `JUDGMENT` falls through to `null`
  (incorrect — should build `JudgmentTarget`). After restart, human-task
  targets are restored with the wrong type and judgment completions are
  dropped entirely.

## Design

### 1. SPI: Rename PlanItemStore to PlanModelStore

Rename the existing `PlanItemStore` SPI (in `common-core`) to
`PlanModelStore`. This SPI is the single persistence boundary for all plan
model state. The rename is mechanical — 3 implementations
(`JpaPlanItemStore`, `InMemoryPlanItemStore`, `CrossTenantPlanItemStore`)
and their injection sites.

New methods on `PlanModelStore` (in addition to existing plan-item methods):

```java
// Compound definitions
void saveCompoundDefinition(CompoundDefinitionSaveRequest request, String tenancyId);
void updateCompoundState(String compoundId, UUID caseId, TaskStatus status,
                         int generation, String tenancyId);
List<CompoundDefinitionRecord> findCompoundsByCaseId(UUID caseId, String tenancyId);
void deleteCompoundsByCaseId(UUID caseId, String tenancyId);

// Case-level plan model state
void savePlanModelState(PlanModelStateSaveRequest request, String tenancyId);
Optional<PlanModelStateRecord> findPlanModelState(UUID caseId, String tenancyId);
void deletePlanModelState(UUID caseId, String tenancyId);

// No new full-case query needed: existing findByCaseId(UUID, String)
// already returns all items with no status filter — use it directly.
```

### 2. PlanItemEntity: Add Missing Columns (PERS-F9)

Add 10 columns to `PlanItemEntity` (7 from PERS-F9 + 3 for saga and scheduling correctness):

| Column | Type | Nullable | Default |
|--------|------|----------|---------|
| `plan_item_type` | VARCHAR (enum) | no | `PRIMITIVE` |
| `parent_compound_id` | VARCHAR | yes | null |
| `completion_semantics` | VARCHAR | yes | null |
| `dispatch_mode` | VARCHAR (enum) | yes | null |
| `planning_strategy` | VARCHAR | yes | null |
| `repeatable` | BOOLEAN | no | false |
| `variant_id` | VARCHAR | yes | null |
| `compensation` | BOOLEAN | no | false |
| `compensates_item_id` | VARCHAR | yes | null |
| `priority` | INT | no | 0 |

Update `toEntity()` and `toRecord()` in `JpaPlanModelStore` to map all
fields bidirectionally. Change `save()` from insert-only to upsert (merge)
so re-saves on status changes don't throw unique-constraint violations.

### 3. CompoundDefinitionEntity

New JPA entity for compound runtime state. Only adapted compounds (created
by `replaceCompound`, `promoteToCompound`, or decomposition) get entity
rows. Original compounds from the CaseDefinition are re-derived at
hydration time (D7).

| Column | Type | Nullable | Notes |
|--------|------|----------|-------|
| `compound_id` | VARCHAR (PK) | no | matches definition ID in DefaultCasePlanModel |
| `case_id` | UUID | no | indexed |
| `name` | VARCHAR | yes | |
| `status` | VARCHAR (enum) | no | PlanItemExecutionState status |
| `generation` | INT | no | adaptation generation counter |
| `parent_compound_id` | VARCHAR | yes | nested compound parent |
| `completion_semantics` | VARCHAR | yes | e.g. `ALL`, `FIRST_WINS`, `M_OF_N:3` |
| `dispatch_mode` | VARCHAR | yes | `ORCHESTRATED` or `CHOREOGRAPHED` |
| `planning_strategy` | VARCHAR | yes | |
| `repeatable` | BOOLEAN | no | false |
| `scoped_bindings` | TEXT (JSON) | yes | adapted scoped binding config |
| `children` | TEXT (JSON) | yes | ordered list of child definition IDs |
| `tenancy_id` | VARCHAR | no | |

**What is NOT stored here:** `entryCondition` and `exitCondition`
(`ExpressionEvaluator` objects). Original (non-adapted) compounds get
these from `CaseDefinition.getCompounds()` during hydration — they are
re-derived, not persisted. Adapted compounds produced by the two
production callers (`DefaultPlanAdaptationEvaluator.applyRevision()` and
`DeeperDecompositionHandler.tryDecompose()`) never set entry/exit
conditions on the compound builder, so there is nothing to persist or
lose. If a future adaptation path sets conditions on adapted compounds,
condition persistence must be revisited.

### 4. PlanModelStateEntity

New JPA entity for case-level plan model state (one row per case):

| Column | Type | Nullable | Notes |
|--------|------|----------|-------|
| `case_id` | UUID (PK) | no | |
| `focus` | VARCHAR | yes | current focus of attention |
| `focus_rationale` | VARCHAR | yes | |
| `resource_budget` | TEXT (JSON) | yes | resource constraints map |
| `requires_threshold_triggered` | TEXT (JSON) | yes | JSON array of binding names |
| `configured` | BOOLEAN | no | whether initial configuration ran |
| `tenancy_id` | VARCHAR | no | |

### 5. Hydration: BlackboardRegistry

Replace the current two-path design (`getOrCreate` for new, `get` for
recovery) with a single entry point following the CaseInstanceLoader
pattern:

```
getOrCreate(caseId, tenancyId, caseDefinition):
  1. Check entries map — return on hit
  2. Load from PlanModelStore:
     a. findByCaseId → all PlanItemRecords (existing method, no status filter)
     b. findCompoundsByCaseId → all CompoundDefinitionRecords
     c. findPlanModelState → PlanModelStateRecord
  3. If store returns nothing → build fresh empty CaseEntry (new case)
  4. If store returns data → build fully-hydrated CaseEntry:
     a. Register compound definitions (from entities + CaseDefinition)
     b. Restore PlanItems via widened restore() (sort by createdAt first — see §7)
     c. Rebuild agenda from PENDING items
     d. Derive completionIndex (worker-keyed from PlanItems + subcase-keyed from EventLog)
     e. Re-derive requiresMetadata from CaseDefinition
     f. Restore focus, budget, requiresThresholdTriggered from PlanModelStateRecord
        onto CasePlanModel; set CaseEntry.configured = PlanModelStateRecord.configured
        (the hydration code has direct access to the CaseEntry before it is returned)
  5. Atomically insert via putIfAbsent — discard if another thread won
```

**Signature change:** `getOrCreate(UUID caseId, String tenancyId)` becomes
`getOrCreate(UUID caseId, String tenancyId, CaseDefinition definition)`.
The `CaseDefinition` parameter is needed for:
- Re-deriving requiresMetadata and scopedBindings for non-adapted compounds
- Re-deriving original compound definitions via `getCompounds()`
- Registering original compound definitions with entry/exit conditions

There are **three** production callers, all of which must be migrated:

| Caller | Migration |
|--------|-----------|
| `PlanningStrategyLoopControl.select()` | Passes `definition` from `ctx.definition()` — no change to call site logic |
| `DefaultGoalDecomposer.decompose()` | `definition` is already in scope (used one line above); pass it as the third argument |
| `CaseCompensationServiceImpl.fireNextCompensationStep()` | Already injects `CaseDefinitionRegistry`; look up definition by case definitionId before calling `getOrCreate` |

The Javadoc on `getOrCreate` already says "Only PlanningStrategyLoopControl should call this method." `DefaultGoalDecomposer` and `CaseCompensationServiceImpl` violate this contract today (pre-existing). The migration for all three callers is mechanical; no new dependencies are introduced.

**Remove `get()` lazy-hydration path.** The existing `get(caseId, tenancyId)`
that does lazy hydration from `findDelegated()` is removed. All callers use
`getOrCreate`. The `get(caseId)` cross-tenant variant remains for
read-only access but does NOT hydrate — it returns whatever is in the map
or null.

**Hydration ordering** (addresses R1-16):
1. Load all data from store (PlanItems, compounds, state) — one batch
2. Register compound definitions first (builds childrenIndex, parentIndex,
   definitionStates)
3. Restore PlanItems second (needs parent compound references for
   parentStageId)
4. Infer non-adapted compound execution state from restored PlanItems
   (see §6 state inference rule)
5. Derive completionIndex — both worker-keyed (from PlanItems) and
   subcase-keyed (from EventLog SUBCASE_STARTED events)
6. Apply case-level state last (requires, focus, budget)

### 6. Compound Hydration Detail

**Adapted compounds** (have CompoundDefinitionEntity rows):
- Reconstruct `PlanItemDefinition.Compound` from the entity: id, name,
  completionSemantics, dispatchMode, planningStrategy, repeatable,
  scopedBindings (from JSON column), children (from JSON column)
- Register via `DefaultCasePlanModel.registerDefinition()` which populates
  `definitions`, `childrenIndex`, `parentIndex`
- Set the execution state from the entity's `status` and `generation`

**Non-adapted compounds** (no entity rows — from original CaseDefinition):
- Iterate `CaseDefinition.getCompounds()` (returns `List<CompoundDeclaration>`)
- For each `CompoundDeclaration`, build `PlanItemDefinition.Compound` using
  the same logic as `CompoundBlackboardPlanConfigurer.configure()`:
  parse `completionSemantics`, `dispatchMode`, `planningStrategy`,
  `repeatable`, `scopedBindings`, `entryCondition`, `exitCondition`
- Register via `registerDefinition()`
- **State inference rule:** after all PlanItems are restored, for each
  non-adapted compound: iterate `compound.scopedBindings().keySet()` and
  look up each binding name in `latestByBinding`. If any matching
  PlanItem has status ≠ PENDING, set compound state to RUNNING.

  This uses `scopedBindings` (available on `PlanItemDefinition.Compound`
  after `registerDefinition()`) rather than `PlanItemRecord.parentCompoundId`,
  because `parentCompoundId` is never populated by any production caller
  of `PlanItemSaveRequest` — all 8 callers pass `null`. The
  `parent_compound_id` column is still added to `PlanItemEntity` (§2)
  for data completeness, but the inference rule must not depend on it.

  The rule is deterministic, avoids multi-cycle re-activation delays
  for nested compounds, and correctly handles event-triggered entry
  conditions that cannot re-fire

**Children index:** Rebuilt automatically by `registerDefinition()` which
walks the compound's children. For adapted compounds, the `children` JSON
column preserves the adapted child list.

### 7. PlanItem Restoration

**Widen `PlanItem.restore()`** to accept all `TaskStatus` values (currently
rejects PENDING, COMPLETED, FAULTED, CANCELLED, OBSOLETE, ESCALATED), and
add three new parameters: `priority` (int), `compensation` (boolean),
`compensatesItemId` (String, nullable). The restore constructor must set all
three. Add matching fields to `PlanItemSaveRequest`, `PlanItemRecord`, and
`PlanItemEntity` (see §2 columns).

**Post-restoration processing by status:**

| Status | Post-processing |
|--------|----------------|
| PENDING | Add to agenda (`PriorityBlockingQueue`) |
| RUNNING | Add to `itemsById` and `latestByBinding` |
| DELEGATED | Add to `itemsById` and `latestByBinding` |
| DISPATCHING | Add to `itemsById` and `latestByBinding` |
| COMPLETED | Add to `itemsById` and `latestByBinding`; contribute to completionIndex derivation |
| FAULTED | Add to `itemsById` and `latestByBinding` |
| CANCELLED | Add to `itemsById` only (not latest) |
| OBSOLETE | Add to `itemsById` only (not latest) |
| ESCALATED | Add to `itemsById` and `latestByBinding` |

**`latestByBinding` rule:** For a given binding, if multiple items exist
(e.g. a FAULTED item replaced by a PENDING retry), only the latest
(by `createdAt`) goes in `latestByBinding`.

**Sort before populate:** Sort the full record list by `createdAt`
ascending before the restoration loop. This guarantees that for any
binding the last write to `latestByBinding` is always the newest item,
regardless of the query's natural order.

**Fix PlanItemRestorer (SURF-F7):** Both target branches are wrong in the
existing code. `HUMAN_TASK` calls `buildJudgmentTarget()` (which returns
`JudgmentTarget` — incorrect); `JUDGMENT` falls through to `null`
(incorrect). The fix addresses both branches:
- `TargetType.HUMAN_TASK` → build `HumanTaskTarget` (rename
  `buildJudgmentTarget()` to `buildHumanTaskTarget()`, returning
  `HumanTaskTarget` with placeholder prompt/title)
- `TargetType.JUDGMENT` → build `JudgmentTarget` (new
  `buildJudgmentTarget()` returning `JudgmentTarget`)

Only `outputMappingExpression` is needed for completion routing — both
target types restore the mapping expression from the record and use
placeholder values for prompt/title.

### 8. CompletionIndex Derivation

Rebuilt at hydration from two sources — no dedicated table.

**Worker-keyed entries** (from persisted PlanItems):

```
For each restored PlanItem with status in {COMPLETED, RUNNING, DELEGATED, DISPATCHING}:
  if record.executorName() != null:
    completionIndex.put(record.executorName(), record.planItemId())
```

This replicates `PlanningStrategyLoopControl.filterAndIndexForDispatch()`
which indexes by `pi.executorName()` — the executor name already on the
PlanItem, not a resolved name from CaseDefinition.

**SubCase-keyed entries** (from EventLog):

```
events = eventLogRepository.findByCaseAndTypes(
    caseId, List.of(CaseHubEventType.SUBCASE_STARTED), tenancyId)
For each event:
  childCaseId = event.getWorkerId()     // stored as workerId by SubCaseExecutionHandler
  bindingName = event.getMetadata().get("bindingName")
  planItem = latestByBinding.get(bindingName)
  if planItem != null:
    completionIndex.put(childCaseId, planItem.id())
```

This replicates `SubCaseExecutionHandler.delegatePlanItem()` which
indexes by `childCaseId.toString()`. Without these entries,
`SubCaseCompletionService.failPlanItem()` and
`PlanItemCompletionHandler.onSubCaseFinished()` find no PlanItem after
restart — the parent PlanItem stays DELEGATED indefinitely.

**New dependency:** `BlackboardRegistry` constructor gains an
`EventLogRepository` parameter (in addition to `PlanModelStore`).
This is only used during hydration.

### 9. Write Points

All plan model mutations that must trigger persistence:

| Mutation | What to persist | Transaction boundary |
|----------|----------------|---------------------|
| `PlanItemTransitionService.transition()` | PlanItem status (already done by #1390) | Existing |
| `registerDefinition()` for adapted compound | CompoundDefinitionEntity | New — wrap in `@Transactional` |
| `replaceCompound()` | Update CompoundDefinitionEntity, re-save children | New — single transaction |
| `promoteToCompound()` | Save new CompoundDefinitionEntity | New — single transaction |
| `DefaultPlanAdaptationEvaluator` post-adaptation | Update generation on CompoundDefinitionEntity | New |
| `setFocus()` / `setResourceBudget()` | Update PlanModelStateEntity | New |
| `markRequiresThresholdTriggered()` | Update PlanModelStateEntity | New |
| `PlanningStrategyLoopControl` first configuration | Save PlanModelStateEntity with `configured=true` | New |
| `addPlanItemIfAbsent()` / `addPlanItem()` | PlanItem save (already done) | Existing |

**Transaction atomicity (R1-09):** Multi-entity writes within a single
planning event are wrapped in one `@Transactional` boundary. For
`replaceCompound()`: the compound entity update, child entity saves, and
PlanItem saves/updates all happen in one transaction. If any part fails,
the entire change rolls back — no partial state.

**Write timing (R1-13):** Eager — each mutation persists immediately. This
is consistent with how `PlanItemTransitionService` already works (immediate
`updateStatus` on every transition). Planning operations are low-frequency
(one per context-change evaluation, not per-tick), so the latency impact
is negligible.

**Write-lock scope (R1-15):** DB writes happen inside the `planLock` write
section for structural mutations (`replaceCompound`, `promoteToCompound`).
This is acceptable because: (a) these operations are already slow (they
rebuild compound structures, potentially call LLM for adaptation), and
(b) they are low-frequency. For non-structural mutations (focus, budget,
requires threshold), writes happen outside any lock — these are simple
field updates with no read-modify-write race.

### 10. Eviction Lifecycle (R1-14)

When `BlackboardRegistry.evict(caseId)` is called (on case terminal
status):

1. Remove the in-memory CaseEntry (existing behavior)
2. Delete CompoundDefinitionEntity rows for the case
3. Delete PlanModelStateEntity for the case
4. PlanItemEntity rows are NOT deleted — they serve as the audit trail
   and are needed if the case is ever re-opened or inspected

The delete calls are **best-effort** — failures are logged at WARN level
and do not throw or block eviction. If compound or state rows are orphaned
(delete failed), a cold-start hydration on the same caseId would re-hydrate
a terminal case. This risk is mitigated by BlackboardRegistry being per-JVM
with sticky case routing (Assumption A1) — the evicting instance is the only
instance serving the case, so cold-start hydration of an orphaned case
requires an independent instance failure during the same eviction window.

Orphan cleanup is tracked in casehubio/engine#1453.

### 11. InMemoryPlanModelStore

The in-memory implementation stores compounds and state in
`ConcurrentHashMap`s alongside the existing plan-item storage. It
implements all new methods for test support. The key behavioral change:
the in-memory store returns **detached copies** of records (established
by #1373 Phase 1), so the existing test suite acts as a detector for
any hydration path that relies on shared references.

### 12. SubCase Persistence

`SubCase` objects are tracked in `DefaultCasePlanModel.subCases`. These
are launched sub-case references (namespace, name, group config,
completion strategy). They are already persisted elsewhere — the
`SubCaseExecutionHandler` writes `SUBCASE_STARTED` events to the event
log, and `SubCaseCompletionService` queries these events. No additional
persistence is needed for this issue.

The in-memory `subCases` list is **not rebuilt at hydration**.
`DefaultCasePlanModel.getSubCases()` has zero production callers;
rebuilding it would require re-querying child case definitions,
re-introducing complexity this design avoids. If a production caller
emerges, reconstruction can be added at that point.

## Testing Strategy

1. **Extend `EngineRestartHarness` tests** (#1373): run a case with
   compounds (decomposed goal, adapted plan, nested compounds), clear
   all in-memory state (simulated restart), then verify:
   - Compound structure is fully restored
   - PlanItem statuses are correct across all types
   - CompletionIndex maps correctly
   - Pending items are in the agenda
   - A worker completion after restart reaches the right compound
   - A judgment completion after restart applies output mapping (SURF-F7)
   - Adaptation generation prevents stale adaptation events
   - A subcase completion after restart marks parent PlanItem COMPLETED
   - A subcase failure after restart marks parent PlanItem FAULTED

2. **Property: hydration idempotency.** Hydrating a case that's already
   in memory returns the existing entry (putIfAbsent semantics). No
   double-registration, no duplicate items.

3. **Property: new case creates no DB rows until first mutation.** A
   freshly created case with no PlanItems yet produces no store reads
   (the store returns empty lists) and no compound/state writes.

4. **Regression: existing planning tests pass unchanged.** The in-memory
   store changes are additive; existing tests should not break.

## Module Impact

| Module | Changes |
|--------|---------|
| `common-core` | Rename `PlanItemStore` → `PlanModelStore`; add compound/state records and methods; add `compensation`, `compensatesItemId`, `priority` to `PlanItemSaveRequest` and `PlanItemRecord` |
| `planning-core` | `BlackboardRegistry` hydration rewrite (new `EventLogRepository` dependency for subcase completionIndex rebuild); `PlanItemRestorer` both-branch fix (HUMAN_TASK → `HumanTaskTarget`, JUDGMENT → `JudgmentTarget`); `PlanItem.restore()` widened with priority/compensation/compensatesItemId; `DefaultCasePlanModel` write-point hooks; update `DefaultCasePlanModel` class comment (remove "Plan state is transient" language) |
| `persistence-jpa-common` | `PlanItemEntity` 10 new columns (7 original + compensation + compensates_item_id + priority); new `CompoundDefinitionEntity`; new `PlanModelStateEntity` |
| `persistence-hibernate` | `JpaPlanModelStore` (renamed) implements new methods; Flyway migration scripts for all new schema (plan_item columns, compound_definition table, plan_model_state table) |
| `planning` | CDI wiring for new `PlanModelStore` injection |
| `planning-spring` | Spring wiring for new `PlanModelStore` injection |

## Out of Scope

- Background cleanup of orphaned entity rows after eviction
- `state` map persistence (`ConcurrentHashMap<String, Object>` for custom
  strategy state) — extensible KV with unknown value types; needs a
  strategy-specific serialization contract. Deferred.
- `AdaptivePlanningStrategy` execution counts (PLAN-15) — the strategy
  has deeper bugs; fixing durability before fixing the strategy wastes
  effort
- DAG execution persistence (PLAN-20) — DagDriver has no production
  callers

## References

- PLAN-11 (audit report `07-planning.md`) — plan state not durable
- PERS-F9 (audit report `08-persistence-schedulers-ledger.md`) — PlanItemEntity drops fields
- SURF-F7 (audit report `10-rest-workadapter-resilience.md`) — judgment target not restored
- #1390 planning-robustness design — PlanItemTransitionService, terminateCompound, planLock
- #1393 case-rehydration design — CaseInstanceLoader pattern
- `plan-type-module-boundary.md` protocol — definition types in api, execution types in common
- `BlackboardRegistry.java` — current hydration code
- `DefaultCasePlanModel.java` — in-memory compound state
- `PlanItemDefinition.java` — sealed interface (Primitive, Compound)
- `PlanItemSaveRequest.java` / `PlanItemRecord.java` — SPI boundary records (already carry compound fields)
- `PlanItemEntity.java` — JPA entity missing 7 fields
- `PlanItemRestorer.java` — only restores HUMAN_TASK targets
- Decision review R1-01 through R1-16
