# Adaptation Binding / Capability Name Resolution

**Issue:** #1447
**Parent:** #1390 (Task 6, Step 5)
**Scale:** S | **Complexity:** Med

## Problem

The adaptation pipeline translates between two namespaces: **bindings**
(case-level wiring points) and **capabilities** (domain-level abstractions).
Several records conflate the two, and `buildCause` never resolves the
capability name at all. The result: strategies that reason in the
capability namespace (GOAP planners, LLM prompts) receive binding names
where they expect capability names.

Six bugs identified (see analysis.md for the full trace):

1. `buildCause` uses binding name for both `stepId` and `capabilityName`
   in `StepCompleted`
2. `GoapRepairStrategy` blacklists by `StepFailed.stepId` (a binding
   name) against GOAP actions (capability namespace) — failed action
   escapes the blacklist
3. `StepFailed` has no `capabilityName` field — strategies cannot
   distinguish binding from capability
4. `resolveBindingName` silently falls back to using capability name as
   binding name when no binding exists — creates phantom plan items
5. `resolveCapabilityName` only handles `CapabilityTarget`, falls back to
   binding name for `SubCaseTarget`
6. All tests use binding name == capability name, so none of these bugs
   are exercised

## Design

### Record changes

**`CompletedStep`** — rename `stepId` → `bindingName`:

```java
public record CompletedStep(
    String bindingName,       // was: stepId
    String capabilityName,
    String description,
    Map<String, Object> output,
    Instant completedAt)
```

No new fields — the record already carries both names, the field name
was just wrong. `bindingName` is used in `applyRevision` for compound
binding reconstruction.

**`PlanStepDescriptor`** — add nullable `bindingName`:

```java
public record PlanStepDescriptor(
    String id,
    String description,
    String capabilityName,
    String bindingName)       // new, nullable
```

Add a convenience constructor for strategy output (no binding name):

```java
public PlanStepDescriptor(String id, String description, String capabilityName) {
    this(id, description, capabilityName, null);
}
```

The `id` field retains its dual semantics: binding name when constructed
by `buildStepDescriptors`, strategy-generated step ID when constructed
by strategies. The explicit `bindingName` field lets `applyRevision`
read the binding name unambiguously from the input descriptors without
relying on `id`.

**`AdaptationCause.StepCompleted`** — rename `stepId` → `bindingName`:

```java
record StepCompleted(String bindingName, String capabilityName, Map<String, Object> output)
```

**`AdaptationCause.StepFailed`** — add `capabilityName`, rename `stepId`:

```java
record StepFailed(String bindingName, String capabilityName, String reason)
```

Both names are needed because different consumers need different
namespaces:
- `extractCritique` needs `bindingName` (diagnostics keyed by binding)
- GOAP blacklist and LLM prompts need `capabilityName`

### Method changes

**`buildCause`** — resolve capability name:

```java
private AdaptationCause buildCause(
    String bindingName, TaskStatus status, CaseDefinition definition) {
  String capabilityName = resolveCapabilityName(bindingName, definition);
  if (status == TaskStatus.COMPLETED) {
    return new AdaptationCause.StepCompleted(bindingName, capabilityName, Map.of());
  } else {
    return new AdaptationCause.StepFailed(bindingName, capabilityName, status.name());
  }
}
```

Add `definition` parameter — available at the call site in
`performAdaptation`.

**`buildStepDescriptors`** — populate `bindingName`:

```java
steps.add(new PlanStepDescriptor(
    bindingName,
    item.getDescription() != null ? item.getDescription() : bindingName,
    capabilityName,
    bindingName));
```

**`resolveCapabilityName`** — handle `SubCaseTarget`:

```java
private static String resolveCapabilityName(String bindingName, CaseDefinition definition) {
  if (definition.getBindings() == null) return bindingName;
  for (var b : definition.getBindings()) {
    if (b.getName().equals(bindingName)) {
      if (b.target() instanceof CapabilityTarget ct) return ct.capability().name();
      if (b.target() instanceof SubCaseTarget st) return st.subCase().name();
    }
  }
  return bindingName;
}
```

**`resolveBindingName`** — return `Optional`, skip unknown capabilities:

```java
private static Optional<String> resolveBindingName(
    String capabilityName, CaseDefinition definition) {
  var bindings = definition.findBindingsByCapability(capabilityName);
  return bindings.isEmpty() ? Optional.empty() : Optional.of(bindings.get(0).getName());
}
```

**`applyRevision`** — resolve bindings up front, skip unknowns:

Pre-resolve all revised step capability names to binding names before
entering the compound-building and plan-item-saving loops. If a
capability name cannot be resolved, log a warning and exclude it. If
no steps survive resolution, log a warning and return early — do not
rebuild the compound or write an event log for an empty revision.

```java
record ResolvedRevisedStep(PlanStepDescriptor step, String bindingName) {}

var resolvedRevised = new ArrayList<ResolvedRevisedStep>();
for (var step : revisedPlan.steps()) {
  Optional<String> resolvedOpt = resolveBindingName(step.capabilityName(), definition);
  if (resolvedOpt.isEmpty()) {
    LOG.warnf("Unknown capability '%s' in revised plan — skipping", step.capabilityName());
    continue;
  }
  resolvedRevised.add(new ResolvedRevisedStep(step, resolvedOpt.get()));
}
if (resolvedRevised.isEmpty()) {
  LOG.warnf("All revised steps reference unknown capabilities — existing plan continues");
  return;
}
```

The two loops then iterate `resolvedRevised` instead of
`revisedPlan.steps()`.

**`applyRevision`** — use `bindingName` from input descriptors:

Replace `pending.id()` and `running.id()` lookups with
`pending.bindingName()` and `running.bindingName()` where the binding
name is needed for plan item resolution and compound binding.

### Strategy call-site fixes

**`GoapRepairStrategy`** line 69-70 — use `capabilityName`:

```java
if (context.cause() instanceof AdaptationCause.StepFailed failed) {
  failedAction = failed.capabilityName();
}
```

**`LlmRepairStrategy`** line 63-65 — use `capabilityName` in prompt,
`bindingName` for diagnostic lookup:

```java
if (context.cause() instanceof AdaptationCause.StepFailed failed) {
  failedStep = failed.capabilityName();    // for LLM prompt
  failureReason = failed.reason();
}
// ...
String critique = extractCritique(adaptCtx.currentContext(), failed.bindingName());
```

**`ForwardReplanRevision`** line 87-91 — use `capabilityName` in prompt,
`bindingName` for diagnostic lookup:

```java
if (context.cause() instanceof AdaptationCause.StepFailed failed) {
  String critique = extractCritique(adaptCtx.currentContext(), failed.bindingName());
  if (critique != null) {
    userPrompt = userPrompt + "\n\nFailure analysis for step '"
        + failed.capabilityName() + "':\n" + critique;
  }
}
```

## Scope boundaries

**In scope:**
- Record field renames and additions listed above
- `buildCause` capability resolution fix
- `resolveCapabilityName` SubCaseTarget coverage
- `resolveBindingName` → Optional with skip-unknown
- Strategy call-site fixes (GOAP, LLM, ForwardReplan)
- Tests with binding name != capability name

**Out of scope (follow-up):**
- Many-to-one binding→capability resolution (`get(0)` ambiguity) —
  needs compound-scoped resolution, separate issue
- `CompletedStep.output` always empty — separate concern
- `ReplanContext.CompletedStep` in coordination-api — different
  abstraction layer, DAG-level not DSL-level

## References

- `analysis.md` — full data flow trace and bug inventory
- `DefaultPlanAdaptationEvaluator.java` lines 332-579
- `GoapRepairStrategy.java` lines 44-91
- `ForwardReplanRevision.java` lines 57-126
- `LlmRepairStrategy.java` lines 54-116
- `CaseDefinition.findBindingsByCapability`
- `decisions.md` — D1: Option A chosen
