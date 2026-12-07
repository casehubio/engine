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

**Cross-repo prerequisite:** Store `PatternDefinition` on `PatternWorkerFunction` in `agency/engine-adapter-core` so the original spec survives the compilation pipeline.

## Category Taxonomy

The API models all 7 front-end categories. Categories backed by `PatternDefinition` data are populated; others return empty until agent-level data sources are wired in.

| Category | Java data source | Populated |
|---|---|---|
| orchestration | `PatternDefinition` subtypes: supervisor, parallel, sequence, loop, htn, swarm | yes |
| deliberation | `PatternDefinition` subtypes: debate, voting, conditional | yes |
| governance | `GovernanceSpec` field on `PatternDefinition` | yes |
| communication | `CommunicationModeSpec` field on `PatternDefinition.Swarm` | yes |
| perception | `WorldDefinition` (agent-level YAML) | no — empty placeholder |
| social | `CognitionDefinition` (agent-level YAML) | no — empty placeholder |
| optimisation | `PromptOptimisationDefinition` (agent-level YAML) | no — empty placeholder |

**Category mapping for PatternDefinition subtypes:**

| PatternDefinition subtype | category | type |
|---|---|---|
| Supervisor | orchestration | supervisor |
| Parallel | orchestration | parallel |
| Sequence | orchestration | sequence |
| Loop | orchestration | loop |
| Htn | orchestration | htn |
| Swarm | orchestration | swarm |
| Debate | deliberation | debate |
| Voting | deliberation | voting |
| Conditional | deliberation | conditional |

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

### Category-specific records

**OrchestrationPatternView** implements PatternView:
- `RoutingView routing`
- `DecompositionView decomposition`
- `ActivationView activation`
- `AggregationView aggregation`
- `List<TerminationView> termination`
- `JudgmentView judgment`
- `GovernanceView governance`

**DeliberationPatternView** implements PatternView:
- `JudgmentView judgment`
- `int maxRounds`
- `AgentRefView judge`
- `RoutingView routing`
- `DecompositionView decomposition`
- `ActivationView activation`
- `AggregationView aggregation`
- `List<TerminationView> termination`
- `GovernanceView governance`

**PerceptionPatternView** implements PatternView:
- (empty placeholder — perception data not yet reachable)

**SocialPatternView** implements PatternView:
- (empty placeholder — social data not yet reachable)

**OptimisationPatternView** implements PatternView:
- (empty placeholder — optimisation data not yet reachable)

**GovernancePatternView** implements PatternView:
- (base fields only — governance is a type discriminant, not a data-rich category)
- Note: `GovernanceSpec` also appears as a sub-field on orchestration/deliberation patterns. When governance is a *sub-field*, it is projected as `GovernanceView` within `OrchestrationPatternView`. `GovernancePatternView` is a standalone category view for patterns whose *primary* category is governance (e.g., judgment, oversight, attestation, trust types). No `PatternDefinition` subtypes map here today — this is forward-looking.

**CommunicationPatternView** implements PatternView:
- (base fields only — communication is a type discriminant, not a data-rich category)
- Note: `CommunicationModeSpec` appears as a sub-field on `PatternDefinition.Swarm`. As a standalone category, communication covers patterns whose primary purpose is channel-execution or channel-summary. No `PatternDefinition` subtypes map here today — this is forward-looking.

### Supporting view records

**AgentRefView:**
- `String type` — worker, human, external, composed, channel
- `String name`
- `String description`
- `List<String> capabilities`
- `String model`

**RoutingView:**
- `String type`
- `String guard`

**AggregationView:**
- `String type`

**TerminationView:**
- `String type`
- `Integer iterations`
- `List<String> resolvedStatuses`
- `Integer maxDisputeRounds`
- `String when`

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

**GovernanceView:**
- `String oversight`
- `String trustRouting`
- `String attestation`

**FailurePolicyView:**
- `String onRoutingFailure`
- `String onDeadlock`
- `AgentRetryView agentRetry`

**AgentRetryView:**
- `Integer maxRetries`
- `String backoff`
- `String backoffStrategy`
- `String onExhausted`

**DecompositionView:**
- `String type`

**ActivationView:**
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
   d. Map `AgentRefSpec` list → `AgentRefView` list (type discriminated)
   e. Map category-specific fields based on the subtype
   f. Construct the appropriate `PatternView` subtype
3. Return collected pattern views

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

## JSON Serialisation

`PatternView` is a sealed interface. Jackson serialises sealed types with `@JsonTypeInfo` for polymorphic handling. The front-end expects a `category` discriminator.

Add to `PatternView`:

```java
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category")
@JsonSubTypes({
    @Type(value = OrchestrationPatternView.class, name = "orchestration"),
    @Type(value = DeliberationPatternView.class, name = "deliberation"),
    @Type(value = PerceptionPatternView.class, name = "perception"),
    @Type(value = SocialPatternView.class, name = "social"),
    @Type(value = OptimisationPatternView.class, name = "optimisation"),
    @Type(value = GovernancePatternView.class, name = "governance"),
    @Type(value = CommunicationPatternView.class, name = "communication"),
})
public sealed interface PatternView { ... }
```

## Testing

### PatternProjectionTest (rest-core)

Unit test following `CoordinationPipelineProjectionTest` pattern:

1. **Supervisor pattern** — build Worker with PatternWorkerFunction carrying a Supervisor PatternDefinition. Verify: category=orchestration, type=supervisor, routing/aggregation/termination mapped.
2. **Debate pattern** — verify: category=deliberation, type=debate, maxRounds and judge mapped.
3. **Swarm pattern** — verify: category=orchestration, type=swarm, swarm-specific fields preserved.
4. **Multiple patterns** — CaseDefinition with 3 workers (2 with patterns, 1 without). Verify: 2 PatternViews returned, non-pattern worker ignored.
5. **Null handling** — PatternDefinition with all optional fields null. Verify: no NPE, null fields passed through.
6. **Agent mapping** — verify AgentRefSpec subtypes (Worker, Human, External, Composed, Channel) map to correct AgentRefView types.

### Integration considerations

No `@QuarkusTest` needed — `PatternProjection` is a plain class with no CDI dependencies, same as `CoordinationPipelineProjection`.

## File inventory

### New files (engine repo)

| File | Module |
|---|---|
| `PatternView.java` | api |
| `OrchestrationPatternView.java` | api |
| `DeliberationPatternView.java` | api |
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
| `GovernanceView.java` (name collision check needed) | api |
| `FailurePolicyView.java` | api |
| `AgentRetryView.java` | api |
| `DecompositionView.java` | api |
| `ActivationView.java` | api |
| `PatternProjection.java` | rest-core |
| `PatternProjectionTest.java` | rest-core (test) |

### Modified files (engine repo)

| File | Change |
|---|---|
| `EngineCaseDefinitionApi.java` | Add `getPatternViews` method |
| `CaseDefinitionService.java` | Add `getPatternViews` method |
| `DefaultEngineCaseDefinitionApi.java` | Implement `getPatternViews` |

### Modified files (agency repo — cross-repo)

| File | Change |
|---|---|
| `PatternWorkerFunction.java` | Add `patternDefinition` field |
| `PatternWorkerFunctionProvider.java` | Deserialize and store PatternDefinition |

## References

- `agency/agentic-yaml/.../spec/PatternDefinition.java` — sealed interface with 9 subtypes
- `agency/agentic-yaml/.../spec/AgentRefSpec.java` — agent reference sealed interface
- `agency/engine-adapter-core/.../PatternWorkerFunction.java` — record carrying compiled pattern
- `agency/engine-adapter-core/.../PatternWorkerFunctionProvider.java` — raw JSON → PatternWorkerFunction
- `rest-core/.../CoordinationPipelineProjection.java` — analog projection pattern
- `api/.../CoordinationPipelineView.java` — analog view record
- `rest-core/.../CaseDefinitionService.java:290` — existing getPipelineProjection
- `mosaic-core/src/types/patterns/index.ts` — front-end PatternCategory union
- `mosaic-core/src/types/patterns/orchestration.ts` — OrchestrationPatternCategory
- `mosaic-core/src/types/patterns/deliberation.ts` — DeliberationPatternCategory
- `mosaic-core/src/types/patterns/perception.ts` — PerceptionPatternCategory
- `mosaic-core/src/types/patterns/social.ts` — SocialPatternCategory
- `mosaic-core/src/types/patterns/optimisation.ts` — OptimisationPatternCategory
- `mosaic-core/src/types/patterns/base.ts` — Governance + Communication categories
- `agency/agentic-yaml/.../spec/world/WorldDefinition.java` — perception data (future)
- `agency/agentic-yaml/.../spec/cognition/CognitionDefinition.java` — social data (future)
- `agency/agentic-yaml/.../spec/PromptOptimisationDefinition.java` — optimisation data (future)
