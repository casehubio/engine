# Strategy Cascade Composition Mode for Routing

**Issue:** casehubio/engine#1444
**Date:** 2026-12-31
**Status:** Design

## Problem

`ComposableAgentRoutingStrategy` blends signals from all `RoutingSignalProvider` implementations in parallel. Every routing decision pays the cost of every provider — including `SemanticSignalProvider` (100-500ms embedding service call) — even when cheap mechanical providers (workload, trust, experience — all <5ms) already produce a high-confidence answer.

There is no cascade mode: try strategies in cost order and stop when the best score exceeds a confidence threshold.

## Design

### New Types

**`RoutingTier` enum** (coordination-api):
```java
public enum RoutingTier {
    MECHANICAL,  // in-memory, no external calls
    LLM          // embedding/LLM service calls
}
```

Ordered by cost — `MECHANICAL.ordinal() < LLM.ordinal()`. The cascade evaluates tiers in ordinal order.

**`CompositionMode` enum** (coordination-api):
```java
public enum CompositionMode {
    BLEND,    // all providers evaluated, scores weighted-averaged (current behaviour)
    CASCADE   // providers evaluated tier-by-tier, early exit on confident result
}
```

### API Changes

**`RoutingSignalProvider`** gains a default method:
```java
default RoutingTier tier() {
    return RoutingTier.MECHANICAL;
}
```

All existing providers (workload, trust, experience, goal, personality) inherit the default. `SemanticSignalProvider` overrides to return `RoutingTier.LLM`.

**`AgentRoutingContext`** gains two fields:
```java
public record AgentRoutingContext(
    UUID caseId,
    String capabilityName,
    JsonNode caseContext,
    String tenancyId,
    List<RetrievedExperience> experiences,
    @Nullable CognitiveDemand cognitiveDemand,
    @Nullable Map<String, Double> routingSignalWeights,
    @Nullable CompositionMode compositionMode,
    @Nullable Double cascadeThreshold) {}
```

- `compositionMode`: null means auto-detect (CASCADE when any provider declares a non-MECHANICAL tier, BLEND otherwise)
- `cascadeThreshold`: null means default 0.8

**`RoutingSignalAssembler`** gains a new method:
```java
public Map<String, RoutingSignal> assembleTier(
    AgentRoutingContext context, List<AgentCandidate> eligible, RoutingTier tier) {
    // filters providers to those matching the given tier, then assembles
}
```

The existing `assemble()` method is unchanged — it evaluates all providers regardless of tier (used by BLEND mode).

**`RoutingSelection`** gains a nullable field:
```java
public record RoutingSelection(
    String strategyId,
    Candidate selected,
    List<Candidate> alternatives,
    @Nullable List<String> skippedTiers) {

    // convenience constructor for existing callers
    public RoutingSelection(String strategyId, Candidate selected, List<Candidate> alternatives) {
        this(strategyId, selected, alternatives, null);
    }
}
```

In CASCADE mode, `Candidate.phase` is set to the resolving tier name (e.g. `"mechanical"`) instead of `"blended"`. `skippedTiers` lists tiers that were not evaluated (e.g. `["llm"]`).

### Cascade Logic in ComposableAgentRoutingStrategy

`select()` determines the effective composition mode:
1. If `context.compositionMode()` is set, use it
2. Otherwise, check if the assembler has providers in multiple tiers — if yes, CASCADE; if no, BLEND
3. BLEND mode: existing behaviour unchanged (call `assembler.assemble()`)

CASCADE mode flow:
```
for each tier in RoutingTier.values() (ordinal order):
    tierSignals = assembler.assembleTier(context, candidates, tier)
    if tierSignals is empty:
        continue  // all-null tier, cascade to next
    merge tierSignals into accumulatedSignals
    blend accumulatedSignals using existing scoring logic
    if bestCandidateScore >= cascadeThreshold:
        return result with phase=tierName, skippedTiers=remaining tiers
return result from all tiers blended (no tier was confident enough)
```

The blending logic (weighted average with Exclude/Escalate short-circuit) is the existing code in `select()` — extracted into a private method and called per-tier-accumulation.

### Threshold Comparison

The threshold is compared against the **best candidate's blended score** from all signals collected so far. This is the same metric the strategy computes for final selection: the highest-scoring non-excluded candidate after weight normalisation.

If two candidates score 0.4 and 0.9 from the MECHANICAL tier and the threshold is 0.8, the best-candidate score (0.9) exceeds the threshold — cascade stops. The 0.9-scoring candidate is selected without invoking the LLM tier.

### Default Behaviour

CASCADE is the default when any provider declares a tier other than MECHANICAL (auto-detection). This avoids paying 100-500ms per routing call when `SemanticSignalProvider` is on the classpath and mechanical signals are already decisive.

Explicit YAML configuration overrides auto-detection in either direction:
```yaml
compositionMode: blend     # force all providers to run always
cascadeThreshold: 0.85     # higher confidence required to skip LLM
```

### YAML DSL Changes

Two new fields on CaseDefinition:
```yaml
# CaseDefinition.yaml $defs additions
compositionMode:
  type: string
  enum: [blend, cascade]
  description: Signal composition mode. 'blend' evaluates all providers;
    'cascade' evaluates tier-by-tier with early exit.
cascadeThreshold:
  type: number
  minimum: 0
  maximum: 1
  description: Minimum best-candidate score to skip remaining tiers in cascade mode.
    Default 0.8.
```

### Wiring

`SpiDefaultBeans.composableAgentRoutingStrategy()` remains unchanged — it produces the strategy with the assembler. The composition mode and threshold flow through `AgentRoutingContext` per-call, not through the bean.

The assembler needs to expose its tier inventory for auto-detection:
```java
public Set<RoutingTier> discoveredTiers() {
    return providers.stream()
        .map(RoutingSignalProvider::tier)
        .collect(Collectors.toCollection(() -> EnumSet.noneOf(RoutingTier.class)));
}
```

### Audit Trail

In CASCADE mode, `RoutingSelection` captures:
- `selected.phase` = resolving tier name (e.g. `"mechanical"`)
- `selected.reason` = includes tier and threshold info (e.g. `"cascade score 0.92 from mechanical tier (threshold 0.80), 2 providers"`)
- `skippedTiers` = `["llm"]` (tiers that were not evaluated)
- `alternatives` = candidates from evaluated tiers only

In BLEND mode, behaviour is unchanged: `phase` = `"blended"`, `skippedTiers` = null.

## Scope

### In scope
- `RoutingTier` enum
- `CompositionMode` enum
- Default `tier()` method on `RoutingSignalProvider`
- `SemanticSignalProvider.tier()` override
- `assembleTier()` method on `RoutingSignalAssembler`
- `discoveredTiers()` method on `RoutingSignalAssembler`
- Cascade logic in `ComposableAgentRoutingStrategy.select()`
- `compositionMode` and `cascadeThreshold` fields on `AgentRoutingContext`
- `skippedTiers` field on `RoutingSelection`
- YAML schema additions
- Tests for cascade behaviour

### Out of scope
- Fixing R-08 (wiring `routingSignalWeights` / `cognitiveDemand` to `AgentRoutingContext`) — pre-existing, separate issue
- More than two tiers — the design supports N tiers via the enum, but only MECHANICAL and LLM are defined initially
- Per-tier threshold — single threshold between all tier boundaries

## References

- `coordination-api/.../ComposableAgentRoutingStrategy.java` — existing strategy
- `coordination-api/.../RoutingSignalAssembler.java` — existing assembler
- `coordination-api/.../RoutingSignalProvider.java` — SPI interface
- `coordination-api/.../RoutingSelection.java` — routing rationale record
- `coordination-api/.../AgentRoutingContext.java` — per-call routing context
- `coordination-api/.../EscalationPolicy.java` — escalation threshold (distinct from cascade)
- `engine-support-core/.../SemanticSignalProvider.java` — expensive provider
- `agency-core/.../ConfidenceThreshold.java` — generic threshold trigger (design influence)
- `reviews/2026-11-28-engine-audit/03-routing-coordination.md` — R-08 known issue
- Decision review: `issue-1444-decision-20261231-065627/responses/reviewer-1.md`
