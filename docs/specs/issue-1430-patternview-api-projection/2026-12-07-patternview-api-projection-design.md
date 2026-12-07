# PatternView API Projection — Design Spec

**Issue:** casehubio/engine#1430
**Branch:** `issue-1430-patternview-api-projection`
**Date:** 2026-12-07

## Problem

Mosaic's `agent-viewer` has 15+ pattern view components that render agency pattern data via a `PatternCategory` discriminated union. The gallery uses static YAML fixtures because there is no API endpoint to fetch real pattern configurations. The engine has the data — `PatternDefinition` sealed interface contains all pattern spec fields — but `WorkerView` projects only flat metadata (name, capabilities, description, definitionRef), exposing none of the pattern structure.

## Solution

Three-layer projection following the `CoordinationPipelineProjection` pattern:

1. **View records** in `api` module — the API contract
2. **Projection** in `rest-core` — maps `PatternDefinition` → view records
3. **Endpoint** on `EngineCaseDefinitionApi` — serves the projection

**Cross-repo prerequisite:** Store `PatternDefinition` on `PatternWorkerFunction` in `agency/engine-adapter-core` so the original spec survives the compilation pipeline. This introduces a new dependency: `engine-adapter-core` → `agentic-yaml` (for `PatternDefinition`), and `rest-core` → `engine-adapter-core` (for `PatternWorkerFunction`). See §Dependency Impact for analysis.

**Note on analog:** `CoordinationPipelineProjection.getPipelineProjection` exists on `CaseDefinitionService` but has zero callers (flagged in the November 2026 engine audit). The new endpoint is properly wired through `EngineCaseDefinitionApi` → `DefaultEngineCaseDefinitionApi` → `CaseDefinitionService`, ensuring it is reachable via the `@McpDomain` route generation.

## Category Taxonomy

The API models all 8 front-end categories. Categories backed by `PatternDefinition` data are populated; others return empty until agent-level data sources are wired in.

| Category | Java data source | Populated |
|---|---|---|
| orchestration | `PatternDefinition` subtypes: supervisor, parallel, sequence, loop, htn, swarm, conditional | yes |
| deliberation | `PatternDefinition` subtypes: debate, voting | yes |
| governance | `GovernanceSpec` field on `PatternDefinition` | yes |
| communication | `CommunicationModeSpec` field on `PatternDefinition.Swarm` | yes |
| playbook | `PlaybookPatternCategory` (front-end taxonomy) | no — empty placeholder |
| perception | `WorldDefinition` (agent-level YAML) | no — empty placeholder |
| social | `CognitionDefinition` (agent-level YAML) | no — empty placeholder |
| optimisation | `PromptOptimisationDefinition` (agent-level YAML) | no — empty placeholder |

**Category mapping for PatternDefinition subtypes:**

| PatternDefinition subtype | category | type | rationale |
|---|---|---|---|
| Supervisor | orchestration | supervisor | |
| Parallel | orchestration | parallel | |
| Sequence | orchestration | sequence | |
| Loop | orchestration | loop | |
| Htn | orchestration | htn | |
| Swarm | orchestration | swarm | |
| Conditional | orchestration | conditional | workflow-shaped (`PatternType.isWorkflowShaped()` returns true) |
| Debate | deliberation | debate | |
| Voting | deliberation | voting | |

## View Records

All in `io.casehub.api.view`, package `api/src/main/java/io/casehub/api/view/`.

### PatternView (sealed interface)

```java
public sealed interface PatternView {
    String category();
    String type();
    String name();
    String description();
    String task();
    List<AgentRefView> agents();
    FailurePolicyView failurePolicy();
}
```

No Jackson annotations — serialisation is handled by the sealed record components. Each record carries `category()` as a component that naturally serialises to JSON. No `@JsonTypeInfo` needed (write-only projection; deserialization not required). This follows protocol PP-20260825-7ad4b1 (jackson-externalized-serialization).

### Category-specific records

**OrchestrationPatternView** implements PatternView:

Common orchestration fields (all `@Nullable`):
- `RoutingView routing`
- `DecompositionView decomposition`
- `ActivationView activation`
- `AggregationView aggregation`
- `List<TerminationView> termination`
- `JudgmentView judgment`
- `GovernanceView governance`

Subtype-specific fields (all `@Nullable`, populated only for the matching subtype):
- `Integer maxIterations` — Loop
- `String exitCondition` — Loop
- `List<BranchView> branches` — Conditional
- `TaskNodeView rootTask` — Htn
- `ExperienceReplayView experience` — Swarm
- `String coordinationModel` — Swarm
- `SwarmInvocationPolicyView invocationPolicy` — Swarm
- `Integer preFilterThreshold` — Swarm
- `TopologyView topology` — Swarm
- `DecisionScopeView scope` — Swarm
- `CommunicationModeView communication` — Swarm

**DeliberationPatternView** implements PatternView:
- `JudgmentView judgment`
- `Integer maxRounds` — Debate
- `AgentRefView judge` — Debate
- `RoutingView routing`
- `DecompositionView decomposition`
- `ActivationView activation`
- `AggregationView aggregation`
- `List<TerminationView> termination`
- `GovernanceView governance`

**PlaybookPatternView** implements PatternView:
- (empty placeholder — playbook data not yet wired)

**PerceptionPatternView** implements PatternView:
- (empty placeholder — perception data not yet reachable from CaseDefinition)

**SocialPatternView** implements PatternView:
- (empty placeholder — social data not yet reachable from CaseDefinition)

**OptimisationPatternView** implements PatternView:
- (empty placeholder — optimisation data not yet reachable from CaseDefinition)

**GovernancePatternView** implements PatternView:
- (base fields only — governance types: judgment, oversight, attestation, trust)
- `GovernanceSpec` also appears as a sub-field on orchestration/deliberation patterns, projected as `GovernanceView`. `GovernancePatternView` is for patterns whose *primary* category is governance. No `PatternDefinition` subtypes map here today.

**CommunicationPatternView** implements PatternView:
- (base fields only — communication types: channel-execution, channel-summary)
- `CommunicationModeSpec` appears as a sub-field on `PatternDefinition.Swarm`. `CommunicationPatternView` is for patterns whose primary category is communication. No `PatternDefinition` subtypes map here today.

### Supporting view records

**AgentRefView:**
- `String type` — worker, human, external, composed, channel
- `String name`
- `String description`
- `List<String> capabilities`
- `String model`
- `String channelId` — Channel only
- `PatternView pattern` — Composed only (recursive)

**RoutingView:**
- `String type`
- `String guard`

**AggregationView:**
- `String type`
- `String auctionType` — Auction subtype

**TerminationView:**
- `String type`
- `Integer iterations` — MaxIterations
- `List<String> resolvedStatuses` — StatusBased
- `Integer maxDisputeRounds` — MaxDisputeRounds
- `String when` — Predicate
- `AgentRefView judge` — JudgeConvergence
- `String role` — Supervisor
- `String signalType` — Supervisor
- `Double threshold` — Convergence
- `String timeout` — Deadline (Duration as ISO-8601 string)

**JudgmentView:**
- `JudgmentTriggerView trigger`
- `JudgmentCallerView caller`

**JudgmentTriggerView:**
- `String type`
- `Double threshold`
- `String extractor`
- `Integer every`

**JudgmentCallerView:**
- `String type`
- `String callerName`
- `List<String> callerNames`
- `AgreementView agreement`

**AgreementView:**
- `String type`
- `Integer minAgreements` — Threshold subtype

**GovernanceView:**
- `OversightView oversight`
- `TrustRoutingView trustRouting`
- `AttestationView attestation`
- `CbrRoutingView cbrRouting`

**OversightView:**
- `String classifier`
- `Boolean reversible`
- `List<String> candidateGroups`

**TrustRoutingView:**
- `Double threshold`
- `Integer minimumObservations`
- `Double borderlineMargin`
- `Double blendFactor`

**AttestationView:**
- `String observer`
- `String capabilityTag`

**CbrRoutingView:**
- `Double similarityWeight`
- `Double recencyWeight`
- `Double frequencyWeight`
- `Double outcomeWeight`

**FailurePolicyView:**
- `String onRoutingFailure`
- `String onDeadlock`
- `AgentRetryView agentRetry`
- `ReplanPolicyView replanPolicy`

**AgentRetryView:**
- `Integer maxRetries`
- `String backoff`
- `String backoffStrategy`
- `String onExhausted`

**ReplanPolicyView:**
- `Integer maxReplans`
- `String fallbackAction`

**DecompositionView:**
- `String type`
- `List<String> methods` — Static
- `Integer maxDepth` — Llm, Hybrid

**ActivationView:**
- `String type`

**BranchView** (Conditional-specific):
- `String condition`
- `AgentRefView agent`
- `String description`

**TaskNodeView** (Htn-specific, recursive):
- `String name`
- `String type` — primitive, compound
- `List<TaskNodeView> subtasks`

**ExperienceReplayView** (Swarm-specific):
- `String bufferType`
- `Integer capacity`
- `String samplingStrategy`

**SwarmInvocationPolicyView:**
- `String type`

**TopologyView:**
- `String type`
- (subtype-specific fields projected via `@Nullable` — roles, policies for Hive; convergence for Distributed)

**DecisionScopeView:**
- `String type`

**CommunicationModeView:**
- `String type`

## Projection

`PatternProjection` class in `rest-core/src/main/java/io/casehub/engine/rest/service/PatternProjection.java`.

### Input/Output

```java
public List<PatternView> project(CaseDefinition def)
```

### Algorithm

1. Iterate `def.getWorkers()`
2. For each worker where `worker.function() instanceof PatternWorkerFunction pwf`:
   a. Read `pwf.patternDefinition()` — the original `PatternDefinition` spec
   b. Determine category from the `PatternDefinition` subtype (see mapping table)
   c. Map common fields: name, description, task, agents, failurePolicy
   d. Map `AgentRefSpec` list → `AgentRefView` list (type discriminated, preserving channelId on Channel and recursive pattern on Composed)
   e. Map subtype-specific fields using pattern matching on the `PatternDefinition` sealed type
   f. Construct the appropriate `PatternView` subtype
3. Return collected pattern views

### Pattern matching

```java
private PatternView mapPattern(PatternDefinition pd) {
    return switch (pd) {
        case PatternDefinition.Supervisor s -> mapOrchestration("supervisor", s);
        case PatternDefinition.Parallel p -> mapOrchestration("parallel", p);
        case PatternDefinition.Sequence s -> mapOrchestration("sequence", s);
        case PatternDefinition.Loop l -> mapLoop(l);
        case PatternDefinition.Htn h -> mapHtn(h);
        case PatternDefinition.Swarm sw -> mapSwarm(sw);
        case PatternDefinition.Conditional c -> mapConditional(c);
        case PatternDefinition.Debate d -> mapDebate(d);
        case PatternDefinition.Voting v -> mapVoting(v);
    };
}
```

### Null handling

All spec fields are `@Nullable`. The projection passes nulls through — the view records accept nullable fields. The front-end already handles optional fields in the `PatternCategory` interfaces.

## Endpoint

### EngineCaseDefinitionApi addition

```java
@AclCheck(resourceType = EngineResourceTypes.CASE_DEFINITION, action = AclAction.READ)
@PlatformQuery("Get pattern views for a case definition")
List<PatternView> getPatternViews(
    @PathParam String namespace,
    @PathParam String name,
    @PathParam String version,
    @ContextParam("tenancyId") String tenancyId);
```

### CaseDefinitionService addition

```java
public List<PatternView> getPatternViews(
    String namespace, String name, String version, String tenancyId) {
  var resolved = resolveDefinition(namespace, name, version);
  return new PatternProjection().project(resolved.def);
}
```

### DefaultEngineCaseDefinitionApi addition

```java
@Override
public List<PatternView> getPatternViews(
    String namespace, String name, String version, String tenancyId) {
  return caseDefinitionService.getPatternViews(namespace, name, version, tenancyId);
}
```

## Cross-Repo Change: agency/engine-adapter-core

### PatternWorkerFunction

Add `PatternDefinition` field to the record:

```java
public record PatternWorkerFunction(
    ExecutionModel<?> model,
    PatternType patternType,
    boolean checkpointingEnabled,
    PlanningConstraints planningConstraints,
    TaskNode<?> rootTask,
    @Nullable PatternJudgmentConfig judgmentConfig,
    @Nullable PatternDefinition patternDefinition)  // NEW
    implements WorkerFunction<Map, Map> { ... }
```

Existing constructors continue to pass `null` for the new field.

### PatternWorkerFunctionProvider

Deserialize `PatternDefinition` from the raw JSON and pass it to the record:

```java
PatternDefinition patternDef = objectMapper.treeToValue(patternNode, PatternDefinition.class);
return new PatternWorkerFunction(model, patternType, checkpointing, constraints, null, judgmentConfig, patternDef);
```

The `PatternDefinition` has Jackson annotations (`@JsonTypeInfo`, `@JsonSubTypes`) so deserialization is straightforward.

### New Maven dependency

`engine-adapter-core/pom.xml` needs `casehub-agency-agentic-yaml` added as a dependency (for `PatternDefinition`). This is a compile-scope dependency.

## Dependency Impact

This design introduces new coupling in the dependency graph:

```
engine/rest-core → agency/engine-adapter-core → agency/agentic-yaml
```

**Before:** `rest-core` was agency-agnostic — it only knew about engine-level abstractions (`CaseDefinition`, `Worker`, `WorkerFunction`).

**After:** `rest-core` gains a compile dependency on `engine-adapter-core` (for `PatternWorkerFunction` instanceof check) and transitively on `agentic-yaml` (for `PatternDefinition` field access).

**Justification:** The projection's purpose is to expose agency-level pattern data. This inherently requires knowledge of the agency types. The alternative — keeping `rest-core` agency-agnostic — would mean either (a) duplicating the pattern type hierarchy in the engine module, or (b) adding an indirection SPI that adds complexity without reducing coupling (the data still flows the same way). The direct dependency is the honest expression of the relationship.

**New Maven dependencies required:**
- `rest-core/pom.xml`: add `casehub-agency-engine-adapter-core`
- `engine-adapter-core/pom.xml`: add `casehub-agency-agentic-yaml`

## Testing

### PatternProjectionTest (rest-core)

Unit test following `CoordinationPipelineProjectionTest` pattern:

1. **Supervisor pattern** — build Worker with PatternWorkerFunction carrying a Supervisor PatternDefinition. Verify: category=orchestration, type=supervisor, routing/aggregation/termination mapped with full detail.
2. **Debate pattern** — verify: category=deliberation, type=debate, maxRounds and judge mapped.
3. **Swarm pattern** — verify: category=orchestration, type=swarm, swarm-specific fields (topology, experience, coordinationModel, invocationPolicy, scope, communication) preserved.
4. **Loop pattern** — verify: maxIterations and exitCondition mapped.
5. **Conditional pattern** — verify: category=orchestration, branches mapped with condition/agent/description per branch.
6. **Htn pattern** — verify: rootTask mapped as recursive TaskNodeView.
7. **Multiple patterns** — CaseDefinition with 3 workers (2 with patterns, 1 without). Verify: 2 PatternViews returned, non-pattern worker ignored.
8. **Null handling** — PatternDefinition with all optional fields null. Verify: no NPE, null fields passed through.
9. **Agent mapping** — verify AgentRefSpec subtypes (Worker, Human, External, Composed, Channel) map to correct AgentRefView with subtype-specific fields (channelId, recursive pattern).
10. **Governance detail** — verify GovernanceView carries full OversightView, TrustRoutingView, AttestationView, CbrRoutingView — not just string names.

### Integration considerations

No `@QuarkusTest` needed — `PatternProjection` is a plain class with no CDI dependencies, same as `CoordinationPipelineProjection`.

## File inventory

### New files (engine repo)

| File | Module |
|---|---|
| `PatternView.java` | api |
| `OrchestrationPatternView.java` | api |
| `DeliberationPatternView.java` | api |
| `PlaybookPatternView.java` | api |
| `PerceptionPatternView.java` | api |
| `SocialPatternView.java` | api |
| `OptimisationPatternView.java` | api |
| `GovernancePatternView.java` | api |
| `CommunicationPatternView.java` | api |
| `AgentRefView.java` | api |
| `RoutingView.java` | api |
| `AggregationView.java` | api |
| `TerminationView.java` | api |
| `JudgmentView.java` | api |
| `JudgmentTriggerView.java` | api |
| `JudgmentCallerView.java` | api |
| `AgreementView.java` | api |
| `GovernanceView.java` | api |
| `OversightView.java` | api |
| `TrustRoutingView.java` | api |
| `AttestationView.java` | api |
| `CbrRoutingView.java` | api |
| `FailurePolicyView.java` | api |
| `AgentRetryView.java` | api |
| `ReplanPolicyView.java` | api |
| `DecompositionView.java` | api |
| `ActivationView.java` | api |
| `BranchView.java` | api |
| `TaskNodeView.java` | api |
| `ExperienceReplayView.java` | api |
| `SwarmInvocationPolicyView.java` | api |
| `TopologyView.java` | api |
| `DecisionScopeView.java` | api |
| `CommunicationModeView.java` | api |
| `PatternProjection.java` | rest-core |
| `PatternProjectionTest.java` | rest-core (test) |

### Modified files (engine repo)

| File | Change |
|---|---|
| `EngineCaseDefinitionApi.java` | Add `getPatternViews` method |
| `CaseDefinitionService.java` | Add `getPatternViews` method |
| `DefaultEngineCaseDefinitionApi.java` | Implement `getPatternViews` |
| `rest-core/pom.xml` | Add `casehub-agency-engine-adapter-core` dependency |

### Modified files (agency repo — cross-repo)

| File | Change |
|---|---|
| `PatternWorkerFunction.java` | Add `patternDefinition` field |
| `PatternWorkerFunctionProvider.java` | Deserialize and store PatternDefinition |
| `engine-adapter-core/pom.xml` | Add `casehub-agency-agentic-yaml` dependency |

## References

- `agency/agentic-yaml/.../spec/PatternDefinition.java` — sealed interface with 9 subtypes
- `agency/agentic-yaml/.../spec/AgentRefSpec.java` — agent reference sealed interface
- `agency/agentic-yaml/.../spec/GovernanceSpec.java` — governance with oversight, trust, attestation, cbr
- `agency/agentic-yaml/.../spec/TerminationSpec.java` — 12 termination subtypes
- `agency/agentic-yaml/.../spec/BranchSpec.java` — conditional branch spec
- `agency/agentic-yaml/.../spec/TaskNodeSpec.java` — HTN recursive task tree
- `agency/agentic-yaml/.../spec/TopologySpec.java` — swarm topology (6 subtypes)
- `agency/agentic-yaml/.../spec/ExperienceReplaySpec.java` — swarm experience replay
- `agency/engine-adapter-core/.../PatternWorkerFunction.java` — record carrying compiled pattern
- `agency/engine-adapter-core/.../PatternWorkerFunctionProvider.java` — raw JSON → PatternWorkerFunction
- `rest-core/.../CoordinationPipelineProjection.java` — analog projection pattern
- `api/.../CoordinationPipelineView.java` — analog view record
- `rest-core/.../CaseDefinitionService.java:290` — existing getPipelineProjection (dead code, no callers)
- `mosaic-core/src/types/patterns/index.ts` — front-end PatternCategory union (8 categories including playbook)
- `mosaic-core/src/types/patterns/orchestration.ts` — OrchestrationPatternCategory
- `mosaic-core/src/types/patterns/deliberation.ts` — DeliberationPatternCategory
- `mosaic-core/src/types/patterns/perception.ts` — PerceptionPatternCategory
- `mosaic-core/src/types/patterns/social.ts` — SocialPatternCategory
- `mosaic-core/src/types/patterns/optimisation.ts` — OptimisationPatternCategory
- `mosaic-core/src/types/patterns/base.ts` — Governance + Communication categories
- `agency/agentic-yaml/.../spec/world/WorldDefinition.java` — perception data (future)
- `agency/agentic-yaml/.../spec/cognition/CognitionDefinition.java` — social data (future)
- `agency/agentic-yaml/.../spec/PromptOptimisationDefinition.java` — optimisation data (future)
- Protocol PP-20260825-7ad4b1 — jackson-externalized-serialization (no Jackson annotations on domain types)
- `.notes/reviews/2026-11-28-engine-audit/10-rest-workadapter-resilience.md:211` — getPipelineProjection dead code flag

## Review Findings Addressed

| Finding | Resolution |
|---|---|
| R1-01: Subtype-specific fields dropped | Added all subtype-specific fields as `@Nullable` to OrchestrationPatternView (Loop, Htn, Swarm, Conditional fields) |
| R1-02: Supporting views flatten to strings | GovernanceView now carries full OversightView/TrustRoutingView/AttestationView/CbrRoutingView. TerminationView carries all 12 subtypes' fields. AgentRefView carries channelId and recursive pattern. AggregationView carries auctionType. AgreementView carries minAgreements. DecompositionView carries methods/maxDepth. FailurePolicyView carries ReplanPolicyView. |
| R1-03: Undeclared Maven dependencies | Added §Dependency Impact section with explicit POM changes and coupling analysis |
| R1-04: Jackson annotations violate protocol | Removed all `@JsonTypeInfo`/`@JsonSubTypes`. Records carry `category()` as component — natural serialisation. No deserialization needed (write-only projection). |
| R1-05: Missing playbook category | Added `PlaybookPatternView` as 8th category (empty placeholder) |
| R1-06: Conditional misplaced in deliberation | Moved Conditional to orchestration. `PatternType.isWorkflowShaped()` returns true for CONDITIONAL. Conditional's `branches` now projected via `BranchView`. |
| R1-07: Analog is dead code | Acknowledged in §Solution note. New endpoint properly wired through `EngineCaseDefinitionApi` → `DefaultEngineCaseDefinitionApi` → `CaseDefinitionService`. |
