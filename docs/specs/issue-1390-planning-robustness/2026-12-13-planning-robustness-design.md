# Planning Robustness Design

**Issue:** casehubio/engine#1390
**Parent:** casehubio/engine#1379 (Phase 2 — A case must never hang silently)
**Scale:** L | **Complexity:** High
**Findings:** PLAN-01, 02, 03, 06, 07, 08, 09, 10, 12, 13, 17, 18, 21

## Problem Statement

The planning subsystem has 13 confirmed defects across four areas that cause
cases to hang silently, compound completion to stall, replanning to corrupt
state, and compensation to report success without running. The root cause is
structural: there is no unified transition protocol, so each handler
independently performs a different subset of post-transition effects.

## Build Order

The four areas have a strict dependency chain:

1. **PlanItemTransitionService** (PLAN-02, 07, 18, 21)
2. **Compound completion** (PLAN-01, 12, 13)
3. **Replanning safety** (PLAN-06, 08, 09, 10, 17)
4. **Compensation** (PLAN-03)

Each area depends on the preceding ones. PlanItemTransitionService is the
spine — compounds, replanning, and compensation all depend on transitions
routing through one place with consistent effects.

---

## 1. PlanItemTransitionService

### Design Principle

A status transition is a state machine event with defined effects determined
by the transition, not by the trigger. The service owns the protocol. Handlers
become event sources that determine *what* transition should happen, then
delegate to the service for *how*.

### Scope

The service handles transitions that need post-transition effects. The
functional criterion: transitions where the planning loop, compound lifecycle,
or adaptation evaluator needs to react. Dispatch transitions (PENDING →
RUNNING/DISPATCHING, → DELEGATED) stay in `PlanningStrategyLoopControl.select()`
— they are internal to the planning loop and don't need post-transition effects.

### API

```java
public class PlanItemTransitionService {

    void transition(UUID caseId, String tenancyId,
                    PlanItem item, TaskStatus targetStatus,
                    TransitionContext context);
}
```

`TransitionContext` carries:
- `cascading` flag with parent compound ID — set by `terminateCompound` to
  suppress per-child compound eval AND CONTEXT_CHANGED dispatch. Without
  this, each child cancellation fires CONTEXT_CHANGED asynchronously,
  creating N wasteful `select()` evaluations and a correctness race where
  `select()` dispatches into a compound mid-cascade (see §2c).
- `faultDisposition` — optional `OutcomeDisposition` (REROUTE, EXHAUSTED,
  FAULT) for → FAULTED transitions, controlling disposition-dependent effects
- Output data, resolution metadata — passed through for event enrichment

### Post-Transition Effect Matrix

| Transition    | Disposition | State Event | Adaptation   | Compound Eval | CONTEXT_CHANGED |
|---------------|-------------|:-----------:|:------------:|:-------------:|:---------------:|
| → COMPLETED   | —           | Yes         | Yes (try/catch) | Yes        | Yes             |
| → FAULTED     | default     | Yes         | Yes (try/catch) | Yes        | Yes             |
| → FAULTED     | REROUTE     | Yes         | No           | No            | Yes             |
| → FAULTED     | FAULT       | Yes         | Yes (try/catch) | Yes        | No              |
| → CANCELLED   | —           | Yes         | No           | Yes           | Yes             |
| → REJECTED    | —           | Yes         | No           | Yes           | Yes             |
| → OBSOLETE    | —           | Yes         | No           | No            | Yes             |
| → ESCALATED   | —           | Yes         | No           | No            | Yes             |
| → SUSPENDED   | —           | Yes         | No           | No            | Yes             |

**Rationale:**
- COMPLETED and FAULTED are execution outcomes — adaptation needs both. The
  evaluator already handles `StepFailed` causes; `WorkerRetryExhaustionHandler`
  already calls adaptation on FAULTED.
- **REROUTE** faults suppress compound eval and adaptation because a replacement
  PlanItem is imminent — the next `select()` cycle creates a fresh PENDING item
  via `addPlanItemIfAbsent`. Running compound eval before the replacement arrives
  would trigger unreachability, faulting the compound prematurely.
- **FAULT** disposition suppresses CONTEXT_CHANGED — the case is terminal, so
  re-evaluation has no purpose. Compound eval still runs to cascade compound
  termination.
- CANCELLED and REJECTED are external decisions — no adaptation, but compound
  eval must check if the compound can still complete (unreachability).
- OBSOLETE is a replanning artifact — the caller (replanning) handles compound
  lifecycle.
- ESCALATED and SUSPENDED are transient — the item isn't terminal, so compound
  eval is not applicable.

### Protocol Order

1. CAS on PlanItem (markCompleted, markFaulted, etc.)
2. Persist to PlanItemStore — `PlanItemStore.updateStatus(planItemId, status,
   tenancyId)`. Synchronous and blocking (PlanItemStore contract). Persist
   failure propagates to the caller — no event fires for unpersisted state.
3. Emit PlanItemStateChangedEvent
4. If applicable: adaptation evaluation (try/catch — failure logged, not
   propagated). Adaptation runs first so it can repair the compound structure
   (via `replaceCompound`) before unreachability evaluation faults it.
5. If applicable: CompoundCompletionEvaluator.evaluate (walk parent chain) —
   calls `evaluateCompletion` then `evaluateUnreachability`
6. Dispatch CONTEXT_CHANGED (unless suppressed by disposition)

CONTEXT_CHANGED fires last, after all effects are complete. This preserves the
existing ordering (PlanItemCompletionHandler fires it at the end) and ensures
the planning loop sees consistent state.

**Ordering rationale:** Adaptation before compound eval preserves the current
code ordering (`PlanItemCompletionHandler`, `WorkerRetryExhaustionHandler`).
The try/catch wrapper fixes PLAN-07 (adaptation failure must not prevent
compound evaluation). If adaptation throws, compound eval runs on the
unmodified compound. If adaptation succeeds and replaces the compound,
compound eval sees the new structure and correctly evaluates reachability.

### Adaptation Terminal Guard

The adaptation evaluator must check
`plan.getDefinitionStatus(compoundId).isTerminal()` and skip if true. This
handles the case where a concurrent transition has already terminated the
compound (e.g., via `applyConcession` or `terminateCompound`). The generation
check alone is not sufficient — compound termination by a concurrent path does
not increment the generation counter.

### Handler Migration

Each handler's job shrinks to: determine what transition should happen based
on the event received, then call `transitionService.transition()`. All
post-transition logic moves to the service.

Example — `ActionGateRejectedPlanItemHandler`:
- Before: marks FAULTED + emits state event (no compound eval, no CONTEXT_CHANGED)
- After: calls `transitionService.transition(item, FAULTED)` — service handles
  all effects

### ESCALATED Exit Path (PLAN-18)

ESCALATED → PENDING on oversight resolution. The item returns to the agenda
for re-dispatch via the normal `select()` cycle. `PlanItem.revertEscalated()`
already exists; a caller must be wired from the oversight resolution path.
CONTEXT_CHANGED fires so the planning loop picks it up.

**Limitation:** ESCALATED is currently transient (not persisted to PlanItemStore,
not restorable). The exit path works within a single JVM lifetime. Cross-restart
persistence is part of PLAN-11 (plan state durability — #1395), which is not in
this issue's scope.

**Binding eligibility:** ESCALATED → PENDING re-dispatch goes through the full
`select()` gating chain: scope filtering, requires evaluation, when-guard
evaluation, and implementation routing. If oversight resolution changes context
such that the binding's when guard evaluates to false, the item remains PENDING
indefinitely. This is a known limitation — a staleness detection mechanism
(future work under #1395) would detect and fault items that remain PENDING
beyond a configurable threshold.

### PLAN-21 Smaller Defects

Addressed as part of the transition service and surrounding code:
- **Check-then-act throws:** the transition service's CAS handles concurrency;
  callers no longer do `COMPLETABLE.contains` followed by `markCompleted`.
- **Dead idempotency guard in DefaultGoalDecomposer:** fix the null
  `parentCompoundId` check so repeated decomposition is idempotent.
- **Unbounded growth:** prune `itemsById` and `agenda` entries when their
  containing compound reaches terminal status. At compound termination:
  `evaluateCompletion` and `hasAnyFaultedParticipant` no longer run,
  adaptation does not fire, and compensation sources from PlanItemStore (§4a).
  Snapshot reads from PlanItemStore for evicted items. `latestByBinding`
  entries for the compound's scoped bindings are also removed. Clean
  `compoundLocks` when compounds terminate.
- **Completion index collisions:** review the workerName-keyed index; scope
  by compound if needed.

**PLAN-22 interaction:** The transition service fires compound eval on every
→ FAULTED transition (except REROUTE). Under MOfN or FirstWins semantics,
a faulted binding is replaced by `addPlanItemIfAbsent` and retried. Each
cycle runs compound eval, which is a no-op (unreachability not triggered
because the replacement keeps `completedCount + liveCount >= m`). This
matches the current `WorkerOutcomeResolvedHandler` behavior for EXHAUSTED
disposition and is not a regression. PLAN-22 (bounded retries) is a
separate concern tracked under #210.

---

## 2. Compound Completion

### 2a. Primitive Exclusion from Completion Counting

`evaluateCompletion` currently counts structural children (via definition
status) and scoped binding participants (via PlanItem status) without
distinguishing Primitive from Compound children.

**Problem:** Decomposition creates Primitive children whose definition status
is never driven to terminal. YAML compounds have no structural children and
work correctly. The dual counting requires 2N items terminal for N steps in
decomposition compounds — a condition that can never be satisfied.

**Fix:** `evaluateCompletion` filters structural children to Compound
definitions only:

```
structural terminal count = children.stream()
    .filter(childId -> definition is Compound)
    .map(definitionStatus)
    .filter(terminal)
    .count()

structural count = children.stream()
    .filter(childId -> definition is Compound)
    .count()

total = structural count + participant binding count
```

Primitive definitions remain in the model — they serve structural/introspection
purposes (plan visualization, adaptation context: `buildCompletedSteps`,
`buildStepDescriptors`). They are structural metadata, not lifecycle
participants.

### 2b. MOfN/FirstWins Count COMPLETED Only

**Problem:** Any terminal status (including FAULTED, CANCELLED) counts toward
thresholds. Under FirstWins, the first faulted item completes the compound as
COMPLETED and terminates healthy siblings.

**Fix:** Count only COMPLETED toward thresholds:

- **All:** complete when all participants are COMPLETED. Fault as soon as any
  single participant reaches a terminal non-COMPLETED status — at that point
  all-COMPLETED is unreachable. This is the unreachability check for All
  semantics.
- **MOfN(m):** complete when COMPLETED count >= m. Fault when
  `completedCount + liveCount < m` (unreachable).
- **FirstWins:** complete when COMPLETED count >= 1. Fault when all
  participants are terminal and none COMPLETED.

**Unreachability as separate concern:** `evaluateCompletion` returns boolean
(is the compound complete?). Unreachability is a separate check with a
different outcome (fault the compound). `CompoundCompletionEvaluator` calls
`evaluateCompletion` first; if false, calls `evaluateUnreachability`. This
keeps each method single-purpose.

**hasAnyFaultedParticipant disposition:** Under the new counting model,
`hasAnyFaultedParticipant` is no longer relevant on the completion path.
If `evaluateCompletion` returns true, the threshold was met with enough
COMPLETED items — the compound is COMPLETED unconditionally. The existing
`hasAnyFaultedParticipant` check in `CompoundCompletionEvaluator.evaluate`
(lines 47-52) is removed. Unreachability always produces FAULTED — there
is no ambiguity about the target status.

**Validation:** `MOfN(m)` where m > participant count is rejected at definition
load time. The validation goes in `PlanItemDefinition.Compound.Builder` so it
applies to all creation paths (YAML, decomposition, adaptation).

### 2c. terminateCompound — Single Cascading Method

**Problem:** Three separate paths terminate compounds, each incomplete:
- `CompoundLifecycleEvaluator.terminateRunningCompounds` — exit condition →
  flips to COMPLETED, no event, no cascade
- `DefaultCasePlanModel.faultCompound` — cancels only PENDING scoped items,
  no event
- `DefaultPlanAdaptationEvaluator.applyConcession` — calls faultCompound,
  writes event log

**Fix:** One method on `CompoundCompletionEvaluator`:

```java
void terminateCompound(UUID caseId, String tenancyId,
                       CasePlanModel plan, String compoundId,
                       TaskStatus targetStatus)
```

Steps:
1. Transition compound definition to `targetStatus` — this runs first so
   that any concurrent `select()` sees the compound as terminal and does
   not dispatch new items for its bindings. Defense-in-depth against
   cascade interleaving.
2. Cancel all non-terminal scoped binding PlanItems — via
   `PlanItemTransitionService` with cascading context
   (`TransitionContext.withinCascade(compoundId)`). Cascading context
   suppresses per-child compound eval AND CONTEXT_CHANGED dispatch.
   Without suppression, each child cancellation fires CONTEXT_CHANGED
   asynchronously; a concurrent `select()` can see the CANCELLED item,
   replace it via `addPlanItemIfAbsent` (which accepts non-active,
   non-COMPLETED items), and create a stranded PENDING item that the
   cascade never catches.
3. Recursively terminate non-terminal child compounds (each follows
   steps 1-5).
4. Emit CompoundCompletedEvent.
5. Evaluate parent compound completion (walk up the tree).

The original transition's protocol step 6 fires one CONTEXT_CHANGED after
the entire cascade completes, ensuring the planning loop re-evaluates with
fully consistent state.

Children are always CANCELLED regardless of whether the compound completed or
faulted — they were stopped externally, not failed internally.

**Worker notification:** When RUNNING PlanItems are cancelled, the running
worker continues until its own timeout. Worker-level cancellation signals are
out of scope for this issue — the PlanItem status correctly reflects
cancellation, and when the worker eventually finishes, the completion handler
skips terminal items.

The three current callers become:
- Exit condition → `terminateCompound(compoundId, COMPLETED)`
- `faultCompound` → removed; callers use `terminateCompound(compoundId, FAULTED)`
- `applyConcession` → `terminateCompound(compoundId, FAULTED)`

---

## 3. Replanning Safety

### 3a. Per-Case Plan Lock

A `ReentrantReadWriteLock` on `DefaultCasePlanModel`. The write lock protects
structural mutations; the read lock protects multi-map read sequences from
seeing partially-updated state.

**Write lock holders:** `replaceCompound`, `promoteToCompound`, and initial
plan configuration (§3f).

**Read lock holders:** `evaluateCompletion`, `hasAnyFaultedParticipant`,
`evaluateUnreachability`, `getCompoundsByStatus`, `getAllCompounds`,
and `CompoundCompletionEvaluator.evaluate` (which walks the parent chain
calling the above methods). These methods read across multiple
ConcurrentHashMaps (`definitions`, `definitionStates`, `childrenIndex`,
`parentIndex`, `latestByBinding`) and need cross-map consistency.

**No lock needed:** Single-map operations (`getPlanItem`,
`getPlanItemByBindingName`, `addPlanItemIfAbsent`) are atomic at the
ConcurrentHashMap key level and don't require the lock.

**Downgrade safety:** `ReentrantReadWriteLock` allows a thread holding the
write lock to also acquire the read lock (downgrade). Code paths that hold
the write lock and call read-locked methods (e.g., `replaceCompound` followed
by `evaluateCompletion` within the same thread) work correctly.

The adaptation evaluator's flow:
1. Build context — snapshot outside lock
2. Evaluate trigger + meta-reasoner + revision strategy (LLM call, up to 120s)
3. Acquire per-case write lock
4. Re-snapshot inside the lock (fixes PLAN-06 stale snapshot)
5. Apply `replaceCompound` atomically
6. Release write lock

The existing per-compound adaptation lock stays for preventing
double-adaptation. The per-case read-write lock prevents structural corruption
and cross-map read inconsistency.

Lock lifecycle: the lock is a field on `DefaultCasePlanModel`. When the case
is evicted and the model is destroyed, the lock is garbage-collected. No
separate registry or cleanup needed.

### 3b. replaceCompound Atomicity (PLAN-06)

Inside the per-case lock:
- **Explicitly obsolete all displaced items.** Iterate non-terminal PlanItems
  for the old compound's scoped bindings. Transition each to OBSOLETE via
  `PlanItemTransitionService`. Items in DELEGATED, SUSPENDED, DISPATCHING,
  ESCALATED — all explicitly obsoleted, not silently removed.
- **Recursive descendant removal.** Nested compounds and their children are
  cleaned up, not just direct children.
- **Preserve compound status.** Don't create fresh PENDING state via
  `registerDefinition`. If the compound was RUNNING, it stays RUNNING after
  replacement. `replaceCompound` needs a registration path that registers new
  children's definition states (fresh PENDING) while preserving the compound's
  own definition status — either by saving and restoring the compound's
  `PlanItemExecutionState` around the `registerDefinition` call, or by
  splitting registration into compound-level and child-level operations.

### 3c. promoteToCompound Lookup Fix (PLAN-08)

`promoteToCompound(bindingName, ...)` looks up `definitions.get(bindingName)`.
Decomposition registers Primitives under IDs like `goal-step-0`, not the
binding name. The lookup returns null and throws.

Fix: look up the parent compound via `parentIndex.get(bindingName)`, then
find the Primitive child that maps to this binding within that compound's
children. Wrap `DeeperDecompositionHandler.tryDecompose` in try/catch so any
failure falls through to the fault path instead of leaving the item RUNNING.

### 3d. Adaptation Binding Resolution (PLAN-09)

`buildCompletedSteps` and `buildStepDescriptors` put the binding name into
`capabilityName`. `applyRevision` scopes `step.capabilityName()` as a binding.
But LLM-revised steps name capabilities, not bindings.

Fix:
- Carry binding name and capability name as separate fields in the step
  descriptor.
- Resolve every revised step against the case definition via
  `findBindingsByCapability`.
- Reject or skip steps naming unknown capabilities.
- Prevent `addPlanItemIfAbsent` from silently dropping revised steps that
  repeat a COMPLETED binding.

### 3e. Dispatch Budget Timing (PLAN-10)

`filterAndIndexForDispatch` CAS-marks items RUNNING/DISPATCHING, then the
external dispatch budget drops the tail. Dropped items are stranded.

Fix: apply the budget inside `filterAndIndexForDispatch`, before the CAS.
Only CAS-mark items that survive the budget filter. Items that don't survive
remain PENDING and are eligible for dispatch on the next `select()` cycle.

### 3f. Configuration Flag Timing (PLAN-17)

`BlackboardRegistry.markConfigured` is called before configurers run. If a
configurer throws, the flag is set but configuration is incomplete. A
concurrent second `select()` sees `isFirstCall = false` while the first is
still configuring, proceeding with an unconfigured plan.

Fix: run configuration under the per-case write lock (§3a). The flow:

1. Acquire per-case write lock
2. Check configured flag
3. If not configured: run configurers, validate compound scoped bindings,
   set configured flag
4. Release write lock

If a configurer throws, the flag is not set — next `select()` retries under
the lock. If configuration fails on repeated `select()` calls, fault the
case with diagnostic information about which configurer failed. Concurrent
`select()` calls block on the write lock during configuration, then proceed
with the read lock seeing fully-configured state.

---

## 4. Compensation

### 4a. Source from PlanItemStore (PLAN-03)

**Problem:** The plan model is evicted on terminal case status.
`getOrCreate(caseId)` returns an empty plan. `getAllPlanItems()` returns
nothing. The case is immediately marked COMPENSATED with nothing run.

**Fix:** Query `PlanItemStore.findByCaseId(caseId)` for `PlanItemRecord`
entries where status is COMPLETED and the binding has a `compensatedBy`
declaration. `PlanItemRecord` has the fields needed: `bindingName`, `status`,
`planItemId`.

The in-memory plan model is still used for executing compensation. The plan
created by `getOrCreate()` is correctly empty — it's populated with new
compensation PlanItems, not original items. Source (what to compensate) comes
from the durable store; execution surface (where compensation PlanItems live)
is the plan model.

### 4b. Mark Compensating Items RUNNING

**Problem:** `dispatchCompensatingBinding` calls `tryMarkDispatching()` for
CapabilityTarget items. They stay in DISPATCHING. `PlanItemCompletionHandler`
only completes RUNNING or DELEGATED, so the saga stalls.

**Fix:** After dispatch, transition compensating items to RUNNING (for
CapabilityTarget) or DELEGATED (for JudgmentTarget/SubCaseTarget), matching
the normal dispatch lifecycle.

### 4c. Route Through PlanItemTransitionService

Compensating item completions go through PlanItemTransitionService.
PlanItemStateChangedEvent fires for all completions (including judgment
completions through `PlanItemCompletionApplier`). The compensation observer
receives the event and advances to the next step.

### 4d. Compensation Lifecycle

**Happy path:**

```
1. Case reaches COMPLETED
2. External trigger calls compensate()
3. Case transitions COMPLETED → COMPENSATING
4. Query PlanItemStore for COMPLETED items with compensatedBy bindings
5. Order in reverse topological order (consumes/produces)
6. Create compensation PlanItem for first item
7. Dispatch → RUNNING (via normal dispatch)
8. Worker completes → PlanItemTransitionService → COMPLETED
9. PlanItemStateChangedEvent fires → compensation observer advances
10. Repeat 6-9 until all compensated
11. Case transitions COMPENSATING → COMPENSATED
```

**Failure path:**

```
7a. Worker faults → PlanItemTransitionService → FAULTED
8a. PlanItemStateChangedEvent fires → compensation observer receives
9a. Case transitions COMPENSATING → COMPENSATION_FAULTED
10a. Compensation may be retried — compensate() accepts
     COMPENSATION_FAULTED as an entry state, resuming from
     the first uncompensated item
```

---

## Findings Coverage

| Finding | Area | Section |
|---------|------|---------|
| PLAN-01 | Compound | 2a. Primitive exclusion |
| PLAN-02 | Transitions | 1. PlanItemTransitionService |
| PLAN-03 | Compensation | 4a-4d |
| PLAN-06 | Replanning | 3a, 3b |
| PLAN-07 | Transitions | 1. Adaptation terminal guard |
| PLAN-08 | Replanning | 3c |
| PLAN-09 | Replanning | 3d |
| PLAN-10 | Replanning | 3e |
| PLAN-12 | Compound | 2b. MOfN/FirstWins counting |
| PLAN-13 | Compound | 2c. terminateCompound |
| PLAN-17 | Replanning | 3f |
| PLAN-18 | Transitions | 1. ESCALATED exit path |
| PLAN-21 | Transitions | 1. Smaller defects |

## Out of Scope

- **PLAN-11 (plan state durability) — #1395:** ESCALATED persistence requires
  PlanItemStore changes. The exit path works within a single JVM lifetime.
  Tracked under Phase 3 (#1380).
- **Worker cancellation signals — #1438:** When terminateCompound cancels
  RUNNING items, the worker continues until timeout. Worker-level cancellation
  is a future improvement. Tracked under #210.
- **Spring compensation (PLAN-04) — #1439:** The CDI-based compensation
  observer is Quarkus-only. Spring parity tracked under Phase 8 (#1385).

## References

- `planning-core/.../plan/DefaultCasePlanModel.java` — plan model, evaluateCompletion, replaceCompound, promoteToCompound, faultCompound
- `planning-core/.../plan/PlanItem.java` — CAS transitions, state machine
- `planning-core/.../plan/PlanItemDefinition.java` — Primitive vs Compound, sealed hierarchy
- `planning-core/.../plan/PlanItemExecutionState.java` — definition status tracking
- `planning-core/.../plan/CompletionSemantics.java` — All, MOfN, FirstWins
- `planning-core/.../handler/CompoundCompletionEvaluator.java` — parent chain walk
- `planning-core/.../handler/PlanItemCompletionHandler.java` — most complete handler (gold standard)
- `planning-core/.../handler/PlanItemCompletionApplier.java` — human-task/judgment path (missing compound eval, adaptation)
- `planning-core/.../handler/WorkerOutcomeResolvedHandler.java` — fault path (missing adaptation)
- `planning-core/.../handler/WorkerRetryExhaustionHandler.java` — exhaustion path (missing CONTEXT_CHANGED)
- `planning-core/.../handler/ActionGateRejectedPlanItemHandler.java` — gate fault (missing compound eval, CONTEXT_CHANGED)
- `planning-core/.../handler/PlanItemEscalationHandler.java` — escalation (PLAN-18)
- `planning-core/.../handler/JudgmentPlanItemHandler.java` — judgment fault (missing compound eval)
- `planning-core/.../subcase/SubCaseExecutionHandler.java` — sub-case wiring (no events at all)
- `planning-core/.../subcase/SubCaseCompletionService.java` — sub-case cancellation (no events)
- `planning-core/.../handler/RequiresThresholdEvaluator.java` — threshold cancel/fault (missing CONTEXT_CHANGED)
- `planning-core/.../adaptation/DefaultPlanAdaptationEvaluator.java` — adaptation evaluator, applyRevision, applyConcession
- `planning-core/.../control/CompoundLifecycleEvaluator.java` — entry/exit conditions
- `planning-core/.../control/PlanningStrategyLoopControl.java` — select(), filterAndIndexForDispatch, configured flag
- `planning-core/.../compensation/CaseCompensationServiceImpl.java` — compensation saga
- `planning-core/.../decomposition/DefaultGoalDecomposer.java` — decomposition creates Primitives + bindings
- `planning-core/.../adaptation/DeeperDecompositionHandler.java` — promoteToCompound caller
- `.notes/reviews/2026-11-28-engine-audit/07-planning.md` — audit report with all PLAN-XX findings
- `.notes/reviews/2026-11-28-engine-audit/PLAN.md` — triage and remediation plan
- `.notes/specs/issue-1390-planning-robustness/decisions.md` — design decisions D1-D9
- Decision review: `/Users/mdproctor/reviews/casehub-engine/issue-1390-decision-20261213-045917/`
