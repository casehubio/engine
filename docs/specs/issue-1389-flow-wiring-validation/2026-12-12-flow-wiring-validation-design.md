# Flow Wiring and Validation — Design

**Issue:** #1389  
**Parent:** #1379 (Phase 2 — A case must never hang silently)  
**Findings:** INTG-F1, F2, F17, F18, F19  
**Scale:** M | **Complexity:** Med

## Problem

The flow module has five defects that cause silent failures at runtime:

1. All YAML `do:` workers without an explicit `document:` block share one cached `WorkflowDefinition` in `WorkflowApplication`. The second worker silently runs the first worker's steps. Triage modifications are also lost to the same cache collision.
2. `casehub:dispatch`, `casehub:judgment`, and `casehub:agent` callable dispatchers are registered as side effects of lazy CDI producers. No production code injects the produced beans, so registration never happens. Any `call: casehub:*` step fails at runtime.
3. `CasehubAgentDispatch` and `CasehubDispatch` have null-guard gaps on `caseInstanceCache.get()`. Call names, `agentId`, and JQ expressions are never validated at definition load — typos surface only at first execution.
4. `AgentTaskBindingResolver` can abort startup on an unexpected exception, and its validation scope doesn't cover flow `agentId` references.
5. The Quarkus `FlowBeans` producer uses a 3-arg constructor for `FlowWorkerFunctionHandler` that sets `triageModProvider = null`, silently disabling triage modifications. `PlaybookWorkerFunctionProvider` has no CDI annotation and is never discovered.

## Design

### 1. Unique workflow definitions per worker (F1)

**`FlowWorkerFunctionProvider.create()`**: when no `document:` block is present, generate the document using the worker's name:

```yaml
document:
  dsl: "1.0.0"
  namespace: "casehub"
  name: "<workerName>"
  version: "1.0.0"
```

The worker name is already available from the YAML conversion context. This gives each doc-less worker a unique `WorkflowDefinitionId` in the `WorkflowApplication` cache.

**Triage-modified variants**: in `FlowWorkerFunctionHandler.execute()`, after `PlaybookTriageModificationApplicator.apply()` produces a modified `Workflow`, set the document version to `1.0.0-<hashOfModifications>` before calling `app.workflowDefinition(effectiveWorkflow)`. The hash is computed from the `ModificationResult.metadata()` map. This guarantees the modified variant gets its own cache entry.

**Worker name propagation**: `FlowWorkerFunctionProvider.create()` currently receives only the raw `JsonNode`. The YAML converter already knows the worker name when it calls the provider — it adds a `_workerName` field to the raw `JsonNode` before passing it to the provider. The provider reads this field, uses it for the document name, and removes it from the node before parsing. No SPI signature change needed.

### 2. Eager dispatcher registration (F2)

**New class `FlowDispatcherStartup`** in `flow/src/main/java/.../quarkus/`:

```java
@ApplicationScoped
public class FlowDispatcherStartup {

    @Inject CasehubDispatch dispatch;
    @Inject CasehubJudgment judgment;
    @Inject CasehubAgentDispatch agentDispatch;
    @Inject CallableDispatchRegistry registry;

    void onStart(@Observes @Priority(100) StartupEvent event) {
        // CDI injection has already forced creation of all three,
        // which triggered their register() calls in the producers.
        // Log confirmation that all three are registered.
    }
}
```

**Replace `CasehubFlowContext` static holder**: `CasehubCallableTaskBuilder` is loaded via ServiceLoader (not CDI) and currently calls `CasehubFlowContext.callableRegistry()`. Replace with `Arc.container().instance(CallableDispatchRegistry.class).get()`. This is the standard Quarkus pattern for ServiceLoader-loaded classes. `CasehubFlowContext` can then be removed entirely.

### 3. Null guards and load-time validation (F17, F18)

**Null guards in dispatch methods**:

- `CasehubAgentDispatch.dispatch()`: null-check `caseInstanceCache.get(execution.caseId())`. Throw `IllegalStateException("Case instance not found in cache: " + caseId)` instead of NPE.
- `CasehubDispatch.dispatch()` and `CasehubDispatch.appendStepLog()`: same null-check pattern.

**Load-time validation in YAML conversion**: add validation during `YamlCaseDefinitionConverter.convertWorkers()` for `do:` workers containing `call:` steps. For each `call:` task in the workflow:

- Validate the call name exists in `CallableDispatchRegistry`. Unknown names fail the definition load with a clear error naming the worker and the invalid call name.
- For `casehub:agent` calls: validate the `agentId` from `with:` resolves in `AgentRegistry`. Missing or unresolvable `agentId` fails the load.
- For any `inputProjection` or `outputProjection` JQ expressions: pre-compile via `JqTransformer` and fail the load on invalid syntax.

**Bootstrap ordering**: this validation requires `CallableDispatchRegistry` and `AgentRegistry` to be populated before definitions are loaded. `FlowDispatcherStartup` (D2) runs at `@Observes @Priority(100) StartupEvent` — before `CaseYamlRegistrar` (priority 200). The startup bean's `@Inject` fields force CDI to create the three dispatchers, which triggers their `register()` calls, populating `CallableDispatchRegistry` before YAML conversion begins. `AgentRegistry` is populated by the agent module's own startup — verify its priority is also below 200.

**`AgentTaskBindingResolver` hardening**: wrap the body of `validate()` in try/catch. Log a warning on exception instead of aborting startup. This is defensive — the primary validation now happens at conversion time.

### 4. Bean wiring cleanup (F19)

**Remove from quarkus `FlowBeans`**:
- `flowWorkerFunctionProvider()` producer method
- `flowWorkerFunctionHandler()` producer method

CDI discovers both classes via their existing `@ApplicationScoped` annotations. `FlowWorkerFunctionHandler` is created via its `@Inject` 4-arg constructor, which injects `Instance<TriageModificationProvider>`. Triage modifications become active.

**Add `@ApplicationScoped` to `PlaybookWorkerFunctionProvider`**: makes it CDI-discoverable. The `WorkerFunctionProviderRegistry` discovers all CDI beans implementing `WorkerFunctionProvider`, so YAML `steps:` playbook workers will have a provider.

**Remove the 3-arg constructor** from `FlowWorkerFunctionHandler` (or make it package-private for tests only). The 4-arg `@Inject` constructor is the only production path.

## Test Plan

Each finding gets a reproducing test before the fix:

| Test | Validates | Finding |
|------|-----------|---------|
| Two doc-less `do:` workers on one `WorkflowApplication`, verify each runs its own steps | Per-worker cache key | F1 |
| Triage-modified execution through a real application, verify modifications take effect | Triage variant cache key | F1 |
| `@QuarkusTest` running a YAML flow with `call: casehub:dispatch` | Eager registration | F2 |
| `@QuarkusTest` running a YAML flow with `call: casehub:judgment` | Eager registration | F2 |
| `@QuarkusTest` running a YAML flow with `call: casehub:agent` | Eager registration | F2 |
| Definition load with invalid call name fails | Load-time call validation | F17 |
| Definition load with missing/invalid agentId fails | Load-time agentId validation | F17 |
| Definition load with bad JQ expression fails | Load-time JQ validation | F17 |
| `AgentTaskBindingResolver` with a failing registry does not abort startup | Resolver hardening | F18 |
| `PlaybookWorkerFunctionProvider` discoverable and handles `steps:` workers | Bean registration | F19 |
| Triage modification applied through CDI-wired handler | TriageModificationProvider injected | F19 |

## Scope Boundaries

**In scope**: the five INTG findings listed above, Quarkus wiring only.

**Out of scope**:
- Spring wiring (INTG-F3, F20) — deferred to Phase 8
- Flow timeout propagation (INTG-F7) — separate issue
- MCP/A2A wiring (INTG-F11, F12, F13) — separate Phase 6 issues
- YAML ReAct wiring (INTG-F5) — Phase 7 decision
- `CasehubCallableTaskBuilder` input model handling (the `with:` → `input` model gap noted in F17) — this is a design question about the input contract, deferred

## References

- `engine-support-core/.../flow/FlowWorkerFunctionProvider.java` — doc-less document generation
- `engine-support-core/.../flow/FlowWorkerFunctionHandler.java` — triage application, 3-arg vs 4-arg constructor
- `engine-support-core/.../flow/CasehubFlowContext.java` — static holder to be replaced
- `engine-support-core/.../flow/CasehubCallableTaskBuilder.java` — ServiceLoader entry point for call dispatch
- `engine-support-core/.../flow/CasehubAgentDispatch.java` — null guard gaps, agentId validation
- `engine-support-core/.../flow/CasehubDispatch.java` — null guard gaps
- `engine-support-core/.../flow/PlaybookWorkerFunctionProvider.java` — missing CDI annotation
- `engine-support-core/.../flow/PlaybookTriageModificationApplicator.java` — triage cache interaction
- `engine-support-core/.../flow/CallableDispatchRegistry.java` — call name registry
- `flow/src/main/java/.../quarkus/FlowBeans.java` — producer methods to remove/modify
- `runtime/.../bootstrap/AgentTaskBindingResolver.java` — startup validation hardening
- `.notes/reviews/2026-11-28-engine-audit/09-integration-support.md` — findings F1, F2, F17, F18, F19
- `.notes/reviews/2026-11-28-engine-audit/PLAN.md` — Phase 2 item 2.8
