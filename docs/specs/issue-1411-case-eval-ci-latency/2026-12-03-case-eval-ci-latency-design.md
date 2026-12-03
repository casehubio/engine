# Case Evaluation CI Latency — Design

**Issue:** #1411
**Branch:** issue-1411-case-eval-ci-latency

## Problem

Two intertwined symptoms in the casehub-all Maven reactor CI:

1. **Correctness:** Output mapping (e.g. `{ vote: . }`) runs at work item CREATED phase instead of terminal state. This causes the case to complete in ~142ms before tests can interact with the human task. The goal `.vote != null` is immediately satisfied because the JQ expression evaluates against the full case context at binding activation time.

2. **Performance:** Case evaluation takes ~19s in the casehub-all reactor vs <1s in standalone engine CI. The reactor context adds more CDI beans and observers to the classpath, potentially causing contention or unnecessary re-evaluation cycles triggered by the premature context changes from the correctness bug.

## Architecture Context

The evaluation pipeline has two paths for work item lifecycle events:

**Work-adapter CDI path** (in-JVM work module):
```
WorkItemLifecycleEmitter.emit()
  → CDI fireAsync(WorkItemEvent)
    → @ObservesAsync in EngineAdapterBeans
      → WorkItemLifecycleAdapter.onWorkItemLifecycle()
        → terminal guard at line 66 (non-terminal → early return)
        → PlanItemCompletionApplier.apply() [work-adapter variant]
          → applyOutputMapping()
          → eventDispatcher.dispatch(CaseContextChangedEvent)
            → DirectDispatch → CaseContextChangedEventHandler.handle()
              → CaseEvaluationSerializer.submit()
```

**Planning-core path** (engine-internal):
```
WorkItemLifecycleCloudEventConsumer
  → PlanItemCompletionApplier.apply() [planning-core variant]
    → applyOutputMapping()
    → eventDispatcher.dispatch(CaseContextChangedEvent)
```

Key finding: `CaseContextChangedEvent` has been migrated to **direct dispatch** (no Vert.x event bus hop). The work-adapter path has a terminal guard. The premature output mapping must come through a path not yet identified — either during binding evaluation in `CaseContextChangedEventHandler.rules()`, through the planning-core applier, or via a different event chain.

## Approach

Reproduce-first with instrumented profiling:

1. **Reproduce** — Run the runtime module test suite and identify tests that demonstrate the latency or premature completion
2. **Instrument** — Add temporary logging at output mapping entry points to trace which call chain fires during CREATED events
3. **Fix correctness** — Guard output mapping to only execute at terminal states, in the identified call path
4. **Re-measure** — Check if the correctness fix also resolves the 19s latency (premature context changes may cause unnecessary re-evaluation cycles)
5. **Address residual latency** — If latency persists after the correctness fix, profile the CDI `fireAsync` path under reactor classpath conditions

## Scope

- Fix the premature output mapping execution
- Eliminate or reduce the 19s CI latency
- Add regression tests for both correctness and timing

## Out of Scope

- Removing the CDI `fireAsync` hop (architectural change — separate issue if needed)
- Changing the direct dispatch pattern (already working correctly)

## References

- `WorkItemLifecycleAdapter.java:66` — terminal guard (non-terminal events return early)
- `EngineAdapterBeans.java:195` — CDI `@ObservesAsync` bridge
- `DirectDispatchRegistrar.java:53` — `CaseContextChangedEvent` direct dispatch registration
- `CaseEvaluationSerializer.java` — lock-based serialization of case evaluations
- `CaseContextChangedEventHandler.java:240` — evaluation entry point
- `PlanItemCompletionApplier.java` (planning-core, line 228) — output mapping application
- `PlanItemCompletionApplier.java` (work-adapter, line 209) — output mapping application
