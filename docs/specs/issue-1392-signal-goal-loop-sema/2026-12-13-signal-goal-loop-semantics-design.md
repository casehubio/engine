# Signal and Goal Loop Semantics — Design

**Issue:** #1392  
**Parent:** #1379 (Phase 2 — A case must never hang silently)  
**Scale:** M | **Complexity:** Med  
**Findings:** LIFE-F15, F16, F17, F18; ROUT-R-10, R-11; CORE-F7

## Problem

The evaluation loop in `CaseContextChangedEventHandler` has five correctness issues that cause redundant work, lost writes, and cascading failures from individual expression errors.

## Changes

### F1: No re-publish when nothing changes

**Affected sites:**

| Site | File | Current behaviour |
|------|------|------------------|
| Bulk signal | `SignalReceivedEventHandler.applyBulkSignalUnderLock` | `setAll` then always publishes `CaseContextChangedEvent` |
| Context signal | `ContextSignalEventHandler.handle` | Sets values then always publishes |
| Local rules | `CaseContextChangedEventHandler.localRules` | Publishes after batched writes regardless of actual change |

**Fix:** At each site, capture the WORKING layer's `asJsonNode()` before writes. After writes, compare with `asJsonNode()` again. If equal, skip the `CaseContextChangedEvent` publish. This mirrors the existing `applyAndDiff` guard on the single/typed signal paths in `SignalReceivedEventHandler`.

For `ContextSignalEventHandler`, also skip the `EventLog` write when nothing changed — an event log saying "context signal applied" with no actual change is misleading.

### F2: Dedupe GOAL_REACHED

**Current:** `goals()` evaluates all goal conditions every cycle. If a goal's condition is true, `GoalReachedEvent` fires — even if it already fired on a previous cycle. The handler writes a duplicate `EventLog` entry and re-runs `evaluateCompletion`.

**Fix:** Add a `Set<String> reachedGoalNames` field on `CaseInstance`. In `goals()`:
1. Filter out goals whose name is already in `reachedGoalNames`
2. Dispatch `GoalReachedEvent` only for newly reached goals
3. Add dispatched goal names to the set

On restart, the set starts empty. The first cycle re-fires reached goals once — harmless because `evaluateCompletion` is idempotent (it queries EventLog for the full set of reached goals).

### F3: Compute changedKeys once per cycle

**Current:** `changedKeys` is computed independently in `observations()` (line 1327) and `localRules()` (line 1417). Since `observations()` records the snapshot to history (line 1332) before `localRules()` runs, `localRules`' computation compares the current snapshot against itself — always returning empty. Local rules that watch for key changes never fire.

**Fix:** Compute `changedKeys` and `changedValues` once at the top of `evaluateAndDispatch`. Pass them as parameters to `observations()` and `localRules()`. History recording stays in `observations()` — both methods use the same pre-computed set.

The `snapshot` (WORKING layer `asJsonNode()`) used for the computation is also computed once and passed down.

### F4: Rule writes to live context

**Current:** `localRules` writes batched values to `((MutableCaseContext) contextSnapshot).writableLayer(WORKING)` — but `contextSnapshot` is a deep copy (via `CaseContextImpl.snapshot()`). Writes go to the copy, not to `caseInstance.getCaseContext()`. If the case is persisted or recovered before the re-published event completes another cycle, local rule writes are lost.

**Fix:** Write batched values to `caseInstance.getCaseContext()` (the live context) instead of `contextSnapshot`. Then publish `CaseContextChangedEvent` with a fresh snapshot from the live context. This matches the pattern used by:
- `ContextSignalEventHandler.handle` (line 53) — writes to live context
- `publishByTarget.contextWrite` (line 542) — writes to live context

### F5: Per-binding try/catch with JQ error surfacing

**Current:** The binding filter loop (lines 371-387) evaluates `cct.getFilter()` and `binding.getWhen()` without try/catch per iteration. One failing expression (JQ syntax error, MVEL runtime exception) aborts all subsequent bindings.

**Fix:** Wrap each binding's filter and when evaluation in a try/catch inside the loop. On failure:
- Log at WARN: binding name, expression type, expression text (when available from the evaluator), and the exception
- For JQ evaluators specifically, extract and include the JQ expression string
- Continue to next binding

This is consistent with the per-agent try/catch already present in:
- `observations()` (line 1371-1393)
- `localRules()` (line 1465-1477)

## Files changed

| File | Change |
|------|--------|
| `runtime/src/main/java/.../handler/SignalReceivedEventHandler.java` | F1: diff guard on `applyBulkSignalUnderLock` |
| `runtime-core/src/main/java/.../handler/ContextSignalEventHandler.java` | F1: diff guard on `handle` |
| `runtime-core/src/main/java/.../handler/CaseContextChangedEventHandler.java` | F2: goal dedupe in `goals()`, F3: changedKeys once in `evaluateAndDispatch`, F4: live context writes in `localRules`, F5: per-binding try/catch in `rules()` |
| `common-core/src/main/java/.../model/CaseInstance.java` | F2: add `reachedGoalNames` Set |

## Testing

Each fix gets its own test verifying the before/after behaviour:

- **F1:** Signal/context signal/rule write that sets the same value → no `CaseContextChangedEvent` dispatched
- **F2:** Goal condition true on two consecutive cycles → only one `GoalReachedEvent`
- **F3:** changedKeys passed to localRules matches the keys that actually changed (not empty)
- **F4:** Local rule write persists on `caseInstance.getCaseContext()` after `localRules` completes
- **F5:** One binding with invalid JQ expression → other bindings still evaluate; warning logged with expression text

## References

- `SignalReceivedEventHandler.java:207-219` — existing applyAndDiff pattern for typed signals
- `CaseContextImpl.java:604-612` — snapshot() deep copy behaviour
- `GoalReachedEventHandler.java:109-154` — evaluateCompletion idempotency
- `ContextHistoryBuffer.java:40` — computeChangedKeys implementation
