# Sub-case lifecycle fixes

Addresses PLAN-05 and PLAN-14 from the Phase 2 robustness audit.
Three changes to make sub-case execution reliable: propagate child
failure to the parent PlanItem, write SUBCASE_STARTED before
starting the child, and load the parent from the repository on a
cache miss.

## Context

`SubCaseExecutionHandler` starts child cases and writes
SUBCASE_STARTED event logs. `SubCaseCompletionService` handles
child terminal events and resumes the parent. Two findings
identify gaps:

- **PLAN-05:** A faulted or cancelled ungrouped child is treated
  as success. `handleUngroupedCompletion` ignores `childStatus`,
  applies the output mapping from the failed child, and marks
  the parent PlanItem COMPLETED.

- **PLAN-14:** The child is started before SUBCASE_STARTED is
  written. A fast child that completes before the log is written
  triggers `handleCompletion`, which finds no entry and silently
  returns. Separately, if the parent is not in the cache, both
  completion paths bail out.

## Fix 1 — Fault propagation in ungrouped path

Branch on `childStatus` in `handleUngroupedCompletion`:

| Child status | Output mapping | Resume parent | PlanItem transition |
|-------------|---------------|--------------|-------------------|
| COMPLETED | apply | yes (SUBCASE_COMPLETED) | dispatch SubCaseExecutionCompleted → COMPLETED |
| FAULTED | skip | yes (SUBCASE_COMPLETED) | transition directly → FAULTED |
| CANCELLED | skip | yes (SUBCASE_COMPLETED) | transition directly → CANCELLED |

The parent case is always resumed — it cannot stay WAITING when
the child has terminated. The PlanItem transition determines how
the compound evaluates the outcome (via evaluateCompletion /
evaluateUnreachability).

For FAULTED/CANCELLED, the PlanItem is transitioned directly
via `transitionService.transition` (the same mechanism
`cancelPlanItemOnRejected` uses for grouped rejections). No
`SubCaseExecutionCompleted` event is dispatched because the
existing `PlanItemCompletionHandler` would mark it COMPLETED.

The SUBCASE_COMPLETED log is written in all cases with
`childStatus` recorded in metadata for audit trail.

Rename the existing `cancelPlanItemOnRejected` to
`failPlanItem` and generalise it to accept the target status
(FAULTED or CANCELLED), since the ungrouped path needs the
same pattern with FAULTED.

## Fix 2 — Write SUBCASE_STARTED before starting child

Add a `startCase` overload to `CaseHubRuntime` that accepts a
pre-allocated UUID:

```java
UUID startCase(CaseDefinition definition, Object inputData,
               UUID caseId, UUID parentCaseId,
               PropagationContext propagationContext);
```

`CaseHubRuntimeImpl` skips `UUID.randomUUID()` and passes the
supplied UUID to `reactor.startCase`.

Reorder `SubCaseExecutionHandler.onSubCaseSchedule`:

1. Validate (recursion depth, definition lookup) — unchanged
2. Pre-generate `childCaseId = UUID.randomUUID()`
3. `delegatePlanItem` — index PlanItem for completion lookup
   (must happen before startCase so a fast child completion
   finds the mapping)
4. Write SUBCASE_STARTED log + set parent WAITING (via
   `handleGrouped` / `handleUngrouped`)
5. Call `startCase` with the pre-allocated UUID

If `startCase` fails (step 4), the parent is WAITING with a
SUBCASE_STARTED log but no child. The existing `faultPlanItem`
catch block handles this — it faults the PlanItem. We also need
to resume the parent from WAITING since there is no child to
complete it. Add a `resumeParentOnStartFailure` call after
`faultPlanItem` in the catch block.

Move the `totalInGroup <= 0` validation before step 2 (the
finding notes it currently runs after the child is started).

## Fix 3 — Load parent on cache miss

Add `CaseInstanceRepository` as a constructor dependency of
`SubCaseCompletionService`.

Extract a helper:

```java
private CaseInstance loadParent(UUID parentCaseId, String tenancyId) {
    CaseInstance parent = caseInstanceCache.get(parentCaseId);
    if (parent != null) return parent;
    parent = caseInstanceRepository
        .findByUuid(parentCaseId, tenancyId)
        .orElse(null);
    if (parent != null) {
        caseInstanceCache.put(parent);
    }
    return parent;
}
```

Replace all `caseInstanceCache.get(parentCaseId)` calls in
both `handleUngroupedCompletion` and `handleGroupedCompletion`
with `loadParent(parentCaseId, event.tenancyId())`.

If `loadParent` returns null, log an error (not warn — this
means the parent was deleted) and return.

## Testing

Each fix gets its own test class in `planning-core`:

- **SubCaseFailPropagationTest** — start parent with ungrouped
  sub-case binding, fault the child, verify PlanItem reaches
  FAULTED, parent case resumes. Same for CANCELLED. Verify
  output mapping is not applied for failed children.

- **SubCaseStartedOrderingTest** — verify SUBCASE_STARTED log
  exists before child completion arrives. Test the startCase
  failure path: verify parent is resumed from WAITING and
  PlanItem is FAULTED.

- **SubCaseParentCacheMissTest** — evict parent from cache
  before child completes, verify completion still processes
  correctly via repository fallback.

## References

- PLAN-05 finding: `.notes/reviews/2026-11-28-engine-audit/07-planning.md`
- PLAN-14 finding: `.notes/reviews/2026-11-28-engine-audit/07-planning.md`
- SubCaseCompletionService: `planning-core/.../subcase/SubCaseCompletionService.java`
- SubCaseExecutionHandler: `planning-core/.../subcase/SubCaseExecutionHandler.java`
- CaseHubRuntime: `api/.../engine/CaseHubRuntime.java`
- CaseHubRuntimeImpl: `runtime/.../engine/CaseHubRuntimeImpl.java`
- Parent issue: casehubio/engine#1379
