# io.casehub.engine.planning.adaptation.AdaptationContext

**Package:** `io.casehub.engine.planning.adaptation`

**Kind:** `record`

## Fields

### `adaptationGeneration` (`int`)

### `caseId` (`java.util.UUID`)

### `completedSteps` (`java.util.List<io.casehub.engine.planning.adaptation.CompletedStep>`)

### `compoundId` (`java.lang.String`)

### `currentContext` (`JsonNode`)

### `definition` (`io.casehub.api.model.CaseDefinition`)

### `goalName` (`java.lang.String`)

### `latestBindingName` (`java.lang.String`)

### `latestStatus` (`TaskStatus`)

### `pendingSteps` (`java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor>`)

### `runningSteps` (`java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor>`)

### `tenancyId` (`java.lang.String`)

## Record Components

### `adaptationGeneration` (`int`)

### `caseId` (`java.util.UUID`)

### `completedSteps` (`java.util.List<io.casehub.engine.planning.adaptation.CompletedStep>`)

### `compoundId` (`java.lang.String`)

### `currentContext` (`JsonNode`)

### `definition` (`io.casehub.api.model.CaseDefinition`)

### `goalName` (`java.lang.String`)

### `latestBindingName` (`java.lang.String`)

### `latestStatus` (`TaskStatus`)

### `pendingSteps` (`java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor>`)

### `runningSteps` (`java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor>`)

### `tenancyId` (`java.lang.String`)

## Constructors

### `public AdaptationContext(java.util.UUID caseId, java.lang.String tenancyId, java.lang.String compoundId, java.lang.String goalName, java.util.List<io.casehub.engine.planning.adaptation.CompletedStep> completedSteps, java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor> pendingSteps, java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor> runningSteps, JsonNode currentContext, io.casehub.api.model.CaseDefinition definition, TaskStatus latestStatus, java.lang.String latestBindingName, int adaptationGeneration)`

#### Parameters

- `caseId` (`java.util.UUID`)
- `tenancyId` (`java.lang.String`)
- `compoundId` (`java.lang.String`)
- `goalName` (`java.lang.String`)
- `completedSteps` (`java.util.List<io.casehub.engine.planning.adaptation.CompletedStep>`)
- `pendingSteps` (`java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor>`)
- `runningSteps` (`java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor>`)
- `currentContext` (`JsonNode`)
- `definition` (`io.casehub.api.model.CaseDefinition`)
- `latestStatus` (`TaskStatus`)
- `latestBindingName` (`java.lang.String`)
- `adaptationGeneration` (`int`)

## Methods

### `public int adaptationGeneration()`

### `public java.util.UUID caseId()`

### `public java.util.List<io.casehub.engine.planning.adaptation.CompletedStep> completedSteps()`

### `public java.lang.String compoundId()`

### `public JsonNode currentContext()`

### `public io.casehub.api.model.CaseDefinition definition()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public java.lang.String goalName()`

### `public final int hashCode()`

### `public java.lang.String latestBindingName()`

### `public TaskStatus latestStatus()`

### `public java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor> pendingSteps()`

### `public java.util.List<io.casehub.engine.planning.adaptation.PlanStepDescriptor> runningSteps()`

### `public java.lang.String tenancyId()`

### `public final java.lang.String toString()`
