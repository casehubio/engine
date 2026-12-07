# Work-adapter reliability — Design

**Issue:** casehubio/engine#1396
**Parent:** #1380 (Phase 3 — Survive a restart)
**Findings:** SURF-F4, F5, F6, F8; INTG-F10, F15

## Problem

The work-adapter and CloudEvent scheduler layers have six reliability defects that together mean:
a plan item can be stuck DELEGATED permanently, late completions can corrupt terminal cases,
quorum gates never resolve, scheduling failures are silent and unbounded, CloudEvent emission
is not crash-safe, and the inbound consumer has trust and loss gaps.

## Scope

Two modules:
- **work-adapter** — in-process schedulers and completion appliers (SURF-F4/F5/F6/F8)
- **engine-support-core** — CloudEvent schedulers and consumer (INTG-F10/F15)

Plus the Quarkus wiring in **work-cloudevent** and Spring wiring in **engine-support-spring**.

## Design

### 1. CDI bean conversion (D6, prerequisite for all other work)

Convert the following `@Produces` POJOs to proper `@ApplicationScoped` CDI beans with
`@Inject` constructor injection:

- `HumanTaskScheduleHandler`
- `JudgmentWorkItemScheduler`
- `PlanItemCompletionApplier`
- `ActionGateCompletionApplier`
- `WorkItemLifecycleAdapter`
- `HumanTaskRecoveryService`

**Why first:** `@Transactional` on POJOs returned from `@Produces` is inert — CDI doesn't
intercept them (SURF-F8). Every subsequent fix that relies on transactional boundaries
depends on this conversion. The `EngineAdapterBeans` class retains only the CDI observer
bridge methods and startup wiring; producer methods are removed.

Consumer dependencies currently passed as `Consumer<T>` lambdas
(`eventDispatcher::dispatch`, `planItemStateChangedEvents::fireAsync`) become `@Inject`
fields on the new beans, injecting `EventDispatcher` or CDI `Event<T>` directly.

**Spring side:** `EngineSupportAutoConfiguration` uses `@Bean` methods which Spring
does intercept for `@Transactional`. The CloudEvent schedulers produced there don't have
the same inertness issue. The Spring wiring changes only to reflect any constructor
signature changes from the fixes in §5 and §6.

### 2. Periodic reconciliation (D1, fixes SURF-F4)

**New class:** `DelegatedItemReconciler` in `work-adapter`, implementing a Quartz job
interface.

**Behaviour:**
1. Query `CrossTenantPlanItemStore.findAllDelegated()` for all DELEGATED plan items.
2. For each item, look up the WorkItem via `WorkItemCreator.findByCallerRef(callerRef)`.
3. If the WorkItem is terminal, apply the completion via `PlanItemCompletionApplier`.
4. If no WorkItem exists (orphaned DELEGATED), log and optionally fault after a
   configurable grace period.
5. Each item is processed in its own try/catch — one failure does not abort the sweep.
6. Gate WorkItems (`GateRef`) are reconciled alongside plan items — the existing recovery
   path only handles `PlanItemRef`.

**Replaces:** `HumanTaskRecoveryService.init()` at startup. The startup path becomes a
single invocation of the reconciler. The periodic job runs on a configurable interval
(default: 5 minutes).

**SPI usage:** All interactions go through `WorkItemCreator`, `PlanItemCompletionApplier`,
and `CrossTenantPlanItemStore` — never through implementation-specific classes. This
ensures it works for both the in-process (work-adapter) and distributed (db-scheduler)
paths.

**Return value:** The work-adapter `PlanItemCompletionApplier.apply` currently returns void.
Change to return an enum (`APPLIED`, `NOT_FOUND`, `ALREADY_TERMINAL`, `CASE_TERMINAL`) so
callers can distinguish outcomes. The recovery log currently claims success even when nothing
was applied (SURF-F4 sub-defect). The planning-core `PlanItemCompletionApplier` also returns
void — add the same return type for parity.

### 3. Terminal case guard and WorkItem cancellation (D2, fixes SURF-F5)

**Cancel on terminal transition:**
Add a `@ObservesAsync CaseLifecycleEvent` observer in `EngineAdapterBeans`. When the
event signals a terminal case state (COMPLETED, CANCELLED, FAULTED, TIMED_OUT):

1. Query `CrossTenantPlanItemStore` for DELEGATED items belonging to that case.
2. For each, cancel the WorkItem via `WorkItemLifecycle.cancel(callerRef)`.
3. Mark the plan item as CANCELLED in the store.
4. Isolate failures per item — one cancel failure does not block others.

**Guard in both PlanItemCompletionApplier classes:**
There are two `PlanItemCompletionApplier` classes with different APIs:
- `io.casehub.work.engine.PlanItemCompletionApplier` (work-adapter) — used by in-process path
- `io.casehub.engine.planning.completion.PlanItemCompletionApplier` (planning-core) — used by CloudEvent consumer

Both must check whether the case is terminal before applying any completion. If so, log
and return early (or return `CASE_TERMINAL` for the work-adapter variant). This handles
the race where a completion arrives between case termination and cancel propagation. The
reconciliation job (§2) also covers this gap.

**SPI usage:** Cancellation goes through `WorkItemLifecycle.cancel`, not direct scheduler
calls. This works for both in-process and distributed paths.

### 4. Quorum gate group routing (D1 sub-decision, fixes SURF-F6)

**Problem:** `WorkItemLifecycleAdapter.onWorkItemGroupLifecycle` filters out `GateRef` —
only `PlanItemRef` passes the `instanceof` check. `ActionGateCompletionApplier.applyGroupCompletion`
exists but has zero callers.

**Fix in `WorkItemLifecycleAdapter.onWorkItemGroupLifecycle`:**

```
CallerRef ref = CallerRef.parse(event.callerRef());
if (ref instanceof GateRef gateRef) {
    gateApplier.applyGroupCompletion(gateRef, event.groupStatus(), ...);
    return;
}
if (!(ref instanceof PlanItemRef piRef)) {
    return;
}
// existing PlanItemRef handling
```

**Additional group statuses:** Currently only COMPLETED and REJECTED are handled in
`applyGroupStatus`. Add handling for FAULTED, EXPIRED, CANCELLED, and OBSOLETE — all
terminal group statuses that currently leave the item DELEGATED forever. For plan items,
these map to the corresponding `markFaulted()`, `markCancelled()`, `markObsolete()`
transitions. Publish `PlanItemStateChangedEvent` for each.

### 5. Bounded dispatch retries (D3, fixes SURF-F8)

**New field:** `dispatchAttempts` on `PlanItemSaveRequest` and `PlanItemRecord`, persisted
in `PlanItemStore`.

**Behaviour in HumanTaskScheduleHandler and JudgmentWorkItemScheduler:**
1. On create failure, increment the attempt counter and save it.
2. If `dispatchAttempts >= MAX_DISPATCH_ATTEMPTS` (default: 3), mark the plan item FAULTED
   instead of reverting to PENDING. Write a `dispatchFailed` signal to the case context
   with the failure reason.
3. If under the limit, revert to PENDING as before (allows re-evaluation to retry).

**Compensate on save failure (SURF-F8 sub-defect):**
If `workItemCreator.create` succeeds but `planItemStore.save` throws, the WorkItem is
orphaned. Wrap in try/catch: on save failure, attempt to cancel the just-created WorkItem
via `WorkItemLifecycle.cancel(callerRef)`, then rethrow.

**Missing tenancy (SURF-F8 sub-defect):**
Add `.tenancyId(request.tenancyId())` to `WorkItemCreateRequest` in
`HumanTaskScheduleHandler`. The judgment and gate schedulers already set it.

### 6. CloudEvent persist-first ordering (D4, fixes INTG-F10)

**All three CloudEvent schedulers** (`CloudEventHumanTaskScheduler`,
`CloudEventJudgmentScheduler`, `CloudEventActionGateScheduler`):

1. **Reverse the order:** save DELEGATED to `planItemStore` first, then emit the CloudEvent.
2. **Deterministic event ID:** derive the CloudEvent ID from `callerRef` (e.g.
   `UUID.nameUUIDFromBytes(callerRef.getBytes(UTF_8))`) instead of `UUID.randomUUID()`.
   This ensures the consumer can deduplicate on redelivery.
3. If emit fails after save, the plan item is DELEGATED with no WorkItem — the periodic
   reconciliation job (§2) detects this and either retries or faults after the grace period.

**Quorum gate gap:** Both `CloudEventActionGateScheduler` and `CloudEventJudgmentScheduler.scheduleGate`
currently skip quorum gates with a warning. This is a known limitation documented in the
code. This issue does not add quorum support to the CloudEvent path — that's a separate
feature. But the skip must throw rather than silently return, so the caller can fault the
item instead of leaving it DELEGATED.

### 7. Consumer trust and resilience (D5, fixes INTG-F15)

**Tenant verification in `WorkItemLifecycleCloudEventConsumer`:**
For all ref types (plan items, judgments, gates), verify that the `tenancyId` from the
CloudEvent matches the case's tenant. Currently this check exists only for gates.

Lookup path: `BlackboardRegistry.get(caseId)` → `CaseInstance` lookup →
`instance.tenancyId`. If the tenant doesn't match, reject the event with a warning.

**Bounded retry:**
Wrap each applier call in a retry loop (max 3 attempts, with backoff). After exhausting
retries, log the failure — the reconciliation job (§2) covers stragglers.

**ESCALATED mapping:**
Currently `ESCALATED → FAULTED`. This is documented in the finding but the mapping is
correct for the engine's semantics: an escalated WorkItem means the plan item cannot
proceed normally. Retain the mapping, add a comment documenting the rationale.

## Ordering

1. **CDI bean conversion** (§1) — prerequisite, unblocks @Transactional for everything else
2. **Terminal case guard** (§3 guard only) — add the case-state check in PlanItemCompletionApplier
3. **Bounded retries + tenancy + save compensation** (§5) — HumanTaskScheduleHandler fixes
4. **Quorum gate routing** (§4) — WorkItemLifecycleAdapter fix
5. **Periodic reconciliation** (§2) — replaces startup-only recovery
6. **Terminal case cancellation** (§3 cancel) — depends on §2 for gap coverage
7. **CloudEvent persist-first** (§6) — engine-support-core changes
8. **Consumer trust and resilience** (§7) — engine-support-core changes

§1-§5 are work-adapter module. §6-§7 are engine-support-core module. §6 and §7 are
independent of each other.

## Test strategy

- **Unit tests** for each fix: mock collaborators, verify the new behaviour (terminal guard,
  retry bounds, group routing, tenant check).
- **Reconciler test:** seed DELEGATED items with terminal WorkItems, run reconciliation,
  assert completions applied. Seed orphaned items (no WorkItem), assert faulted after grace.
- **CDI integration test:** verify @Transactional actually fires on the converted beans
  (the existing `HumanTaskScheduleHandlerAtomicityTest` pattern).
- **CloudEvent round-trip test:** extend `DistributedHumanTaskRoundTripTest` to cover
  persist-first ordering and deterministic IDs.
- **Existing tests** must continue to pass — the CDI conversion changes wiring but not
  behaviour.

## References

- SURF-F4,F5,F6,F8: `.notes/reviews/2026-11-28-engine-audit/10-rest-workadapter-resilience.md`
- INTG-F10,F15: `.notes/reviews/2026-11-28-engine-audit/09-integration-support.md`
- `work-adapter/src/main/java/io/casehub/work/engine/WorkItemLifecycleAdapter.java`
- `work-adapter/src/main/java/io/casehub/work/engine/HumanTaskScheduleHandler.java`
- `work-adapter/src/main/java/io/casehub/work/engine/PlanItemCompletionApplier.java`
- `work-adapter/src/main/java/io/casehub/work/engine/ActionGateCompletionApplier.java`
- `work-adapter/src/main/java/io/casehub/work/engine/EngineAdapterBeans.java`
- `work-adapter/src/main/java/io/casehub/work/engine/recovery/HumanTaskRecoveryService.java`
- `engine-support-core/src/main/java/io/casehub/engine/work/cloudevent/CloudEventHumanTaskScheduler.java`
- `engine-support-core/src/main/java/io/casehub/engine/work/cloudevent/CloudEventJudgmentScheduler.java`
- `engine-support-core/src/main/java/io/casehub/engine/work/cloudevent/CloudEventActionGateScheduler.java`
- `planning-core/src/main/java/io/casehub/engine/planning/completion/PlanItemCompletionApplier.java`
- `engine-support-core/src/main/java/io/casehub/engine/work/cloudevent/WorkItemLifecycleCloudEventConsumer.java`
- `work-cloudevent/src/main/java/io/casehub/engine/work/cloudevent/quarkus/WorkCloudEventBeans.java`
- `engine-support-spring/src/main/java/io/casehub/engine/support/spring/EngineSupportAutoConfiguration.java`
- PP-20260723-c4c1cf: virtual-thread handler convention (@RunOnVirtualThread + void for @ConsumeEvent)
- decisions.md: `.notes/specs/issue-1396-work-adapter-reliability/decisions.md`
