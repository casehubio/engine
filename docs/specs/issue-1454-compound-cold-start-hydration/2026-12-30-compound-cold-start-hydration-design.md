# Non-adapted compound cold-start hydration

**Issue:** casehubio/engine#1454
**Branch:** issue-1454-compound-cold-start-hydration
**Scale:** S | **Complexity:** Med

## Problem

On cold start, `BlackboardRegistry.getOrCreate()` hydrates adapted compounds from `CompoundDefinitionRecord` rows and restores plan items from `PlanItemRecord` rows. Non-adapted compounds — those declared in the CaseDefinition YAML that have never been modified at runtime — have no DB rows. They are currently registered by `CompoundBlackboardPlanConfigurer.configure()`, which runs on the first planning loop via `PlanningStrategyLoopControl.select()` when `markConfigured()` returns true.

When `configured=true` is restored from the state record (a previously-run case), `markConfigured()` returns false and the configurer never runs. Non-adapted compounds are permanently missing from the plan model: no definitions, no index entries, no scoped bindings, no entry/exit conditions.

## Solution

Introduce `DefaultCasePlanModel.restoreDefinition(CompoundDeclaration cd)` — a new method that populates all index structures (`definitions`, `definitionStates`, `childrenIndex`, `parentIndex`, scoped binding entries) with full fidelity from the CaseDefinition, without calling `persistCompound()`.

### Why not call `registerDefinition()`?

`registerDefinition()` calls `persistCompound()` unconditionally, which writes `CompoundDefinitionEntity` rows for every compound it registers. For non-adapted compounds, this violates #1395 D7's invariant: only adapted compounds have entity rows. On the second restart, those spurious rows appear in `compoundRecords` and the full-fidelity path is bypassed — entry/exit conditions and Participation values are silently lost forever because `CompoundDefinitionRecord` does not store them.

## Changes

### 1. `PlanItemDefinition.Compound.fromDeclaration(CompoundDeclaration cd)`

New static factory method on `PlanItemDefinition.Compound` that converts a `CompoundDeclaration` to a `PlanItemDefinition.Compound` with full fidelity:

- Completion semantics (parsed from YAML DSL format: `"all"`, `"firstWins"`, integer for M-of-N)
- Dispatch mode (parsed from YAML DSL format: `"CHOREOGRAPHED"`, `"ORCHESTRATED"`)
- Planning strategy
- Repeatable flag
- Entry/exit conditions (`ExpressionEvaluator` instances)
- Scoped bindings with `Participation` values
- Deterministic compound ID: `UUID.nameUUIDFromBytes(cd.name().getBytes(UTF_8))` (see §Compound ID stability)

The YAML DSL parsing logic (completion semantics, dispatch mode) is absorbed into `fromDeclaration()` as private static helpers on `PlanItemDefinition.Compound`. This avoids any dependency on `CompoundBlackboardPlanConfigurer` — `PlanItemDefinition` is a pure interface/record type and must not depend on application-layer CDI beans.

The existing `BlackboardRegistry.parseCompletionSemantics()` handling the DB enum format (`"ALL"`, `"FIRST_WINS"`, `"M_OF_N:3"`) is retained unchanged for the adapted-compound DB-hydration path. The two parsing formats serve different input sources and must not be unified.

### 2. Refactor `CompoundBlackboardPlanConfigurer.configure()`

Replace the inline builder chain with a call to `PlanItemDefinition.Compound.fromDeclaration(cd)`. The `parseCompletionSemantics()` and `parseDispatchMode()` helpers on `CompoundBlackboardPlanConfigurer` become dead code and are removed.

### 3. `DefaultCasePlanModel.restoreDefinition(CompoundDeclaration cd)`

New method that:

1. Calls `PlanItemDefinition.Compound.fromDeclaration(cd)` to build the compound
2. Populates `definitions`, `definitionStates`, `childrenIndex`, `parentIndex`, and scoped binding entries — the same index structures that `registerDefinition()` populates
3. Does NOT call `persistCompound()`
4. Applies the **state inference rule**: iterates the compound's `scopedBindings().keySet()`, looks up each binding name in the existing plan items (restored before compounds in `getOrCreate()`). If any matching PlanItem has status != PENDING, forces the compound's execution state to RUNNING via `definitionStates.get(compound.id()).forceTransition(TaskStatus.RUNNING)`

The state inference rule is necessary because:
- The compound was already activated before the restart
- Re-evaluating its entry condition after cold start is semantically wrong — entry conditions gate initial activation, not re-activation
- Compounds with event-triggered entry conditions that depend on non-reproducible state (a transient signal that fired once) would be permanently stuck at PENDING without this rule

### 4. New block in `BlackboardRegistry.getOrCreate()`

After the adapted-compound restoration loop and before state record restoration:

- **Guard:** `definition != null && definition.getCompounds() != null && stateRecord.isPresent() && state.configured()`
- Build a `Set<String>` of compound IDs already restored from `compoundRecords`
- For each `CompoundDeclaration cd` in `definition.getCompounds()`:
  - Compute `deterministicId = UUID.nameUUIDFromBytes(cd.name().getBytes(UTF_8)).toString()`
  - If `deterministicId` is NOT in the restored set, call `dcpm.restoreDefinition(cd)`

The guard ensures this only runs for cold-start of previously-configured cases. For first-ever case creation (`configured=false`), the existing configurer path runs via `markConfigured()`.

## Compound ID stability

`CompoundDeclaration` has no `id` field. `PlanItemDefinition.Compound.Builder` defaults to `UUID.randomUUID()`. Without a deterministic ID, each cold start generates a different UUID for the same logical compound, corrupting all index structures keyed by compound ID (`childrenIndex`, `parentIndex`, `definitionStates`, `adaptationGenerations`).

Fix: `fromDeclaration()` generates the ID as `UUID.nameUUIDFromBytes(cd.name().getBytes(UTF_8))`. This is deterministic, stable across restarts, and collision-resistant within the name-uniqueness guarantee already on `CompoundDeclaration` ("compound name — unique within the definition").

## Matching criterion

Match non-adapted compounds by `compoundId`, not by name. Adaptation mutates the name field — `DefaultPlanAdaptationEvaluator.applyRevision()` sets `name = compoundId` (a UUID string). Name-based matching would miss adapted compounds entirely.

**Pre-D3 migration gap:** Cases created before this change used `UUID.randomUUID()` in `configure()`. If those cases also had compound adaptations, the adapted entity row has a random `compoundId` that won't match the new deterministic UUID. This is accepted as a known migration issue for a pre-release project. Resolution: evict the affected case or run a one-time data migration.

## What doesn't change

- The configurer still runs on first `select()` when `configured=false` — first-ever case creation is unaffected
- Adapted-compound restoration from `CompoundDefinitionRecord` is unaffected
- `registerDefinition()` is not modified
- `BlackboardRegistry.parseCompletionSemantics()` (DB enum format) is unaffected

## Edge cases

| Scenario | Behavior |
|----------|----------|
| Cold start before first planning loop | `configured=false` → configurer runs → non-adapted compounds registered normally |
| Cold start after first loop, no adaptations | All compounds in `compoundRecords` → deterministic IDs match → nothing restored from definition |
| Cold start after first loop, some adapted | Adapted in `compoundRecords`, non-adapted restored via `restoreDefinition()` |
| Definition evolves (new compound added) | New compound not in `compoundRecords` → restored from definition |
| Pre-D3 case with adaptations | Deterministic ID doesn't match random ID → phantom compound alongside adapted one (migration gap, accepted) |

## Testing strategy

1. **Unit test:** `DefaultCasePlanModel.restoreDefinition()` populates all index structures without persistence
2. **Unit test:** `PlanItemDefinition.Compound.fromDeclaration()` produces full-fidelity compound with deterministic ID
3. **Unit test:** State inference rule — compound with active binding PlanItems transitions to RUNNING
4. **Integration test:** Cold start with `configured=true` and non-adapted compounds — verify they appear in `getAllCompounds()` with entry/exit conditions and scoped bindings
5. **Integration test:** Cold start with mix of adapted and non-adapted compounds — verify adapted state is preserved, non-adapted are restored from definition
6. **Unit test:** Deterministic ID stability — same name produces same UUID across calls; different names produce different UUIDs
7. **Unit test:** Compound with no scoped bindings — state inference rule iterates empty set, compound stays PENDING (correct: no evidence of activation)
8. **Regression test:** First-ever case creation still works via configurer path (no behavioral change)

## References

- `BlackboardRegistry.java:88-215` — getOrCreate hydration path
- `CompoundBlackboardPlanConfigurer.java:30-48` — existing configure logic
- `DefaultCasePlanModel.java:234-252` — registerDefinition (calls persistCompound)
- `DefaultCasePlanModel.java:604-614` — restoreCompoundState
- `DefaultCasePlanModel.java:616-637` — persistCompound (writes entity rows)
- `PlanItemDefinition.java:40-165` — Compound record and builder
- `CompoundDeclaration.java` — YAML declaration record
- `CompoundDefinitionRecord.java` — DB record (no entry/exit conditions or Participation)
- `PlanningStrategyLoopControl.java:75-83` — markConfigured gate
- `CompoundLifecycleEvaluator.java` — activatePendingCompounds self-correction limitations
- casehubio/engine#1395 — plan model durability (D7: only adapted compounds have rows; §6: state inference rule)
- casehubio/engine#1454 — this issue
