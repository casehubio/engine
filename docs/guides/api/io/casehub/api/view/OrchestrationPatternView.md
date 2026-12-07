# io.casehub.api.view.OrchestrationPatternView

**Package:** `io.casehub.api.view`

**Kind:** `record`

## Fields

### `activation` (`io.casehub.api.view.ActivationView`)

### `agents` (`java.util.List<io.casehub.api.view.AgentRefView>`)

### `aggregation` (`io.casehub.api.view.AggregationView`)

### `branches` (`java.util.List<io.casehub.api.view.BranchView>`)

### `category` (`java.lang.String`)

### `communication` (`io.casehub.api.view.CommunicationModeView`)

### `coordinationModel` (`java.lang.String`)

### `decomposition` (`io.casehub.api.view.DecompositionView`)

### `description` (`java.lang.String`)

### `exitCondition` (`java.lang.String`)

### `experience` (`io.casehub.api.view.ExperienceReplayView`)

### `failurePolicy` (`io.casehub.api.view.FailurePolicyView`)

### `governance` (`io.casehub.api.view.GovernanceView`)

### `invocationPolicy` (`io.casehub.api.view.SwarmInvocationPolicyView`)

### `judgment` (`io.casehub.api.view.JudgmentView`)

### `maxIterations` (`java.lang.Integer`)

### `name` (`java.lang.String`)

### `preFilterThreshold` (`java.lang.Integer`)

### `rootTask` (`io.casehub.api.view.TaskNodeView`)

### `routing` (`io.casehub.api.view.RoutingView`)

### `scope` (`io.casehub.api.view.DecisionScopeView`)

### `task` (`java.lang.String`)

### `termination` (`java.util.List<io.casehub.api.view.TerminationView>`)

### `topology` (`io.casehub.api.view.TopologyView`)

### `type` (`java.lang.String`)

## Record Components

### `activation` (`io.casehub.api.view.ActivationView`)

### `agents` (`java.util.List<io.casehub.api.view.AgentRefView>`)

### `aggregation` (`io.casehub.api.view.AggregationView`)

### `branches` (`java.util.List<io.casehub.api.view.BranchView>`)

### `category` (`java.lang.String`)

### `communication` (`io.casehub.api.view.CommunicationModeView`)

### `coordinationModel` (`java.lang.String`)

### `decomposition` (`io.casehub.api.view.DecompositionView`)

### `description` (`java.lang.String`)

### `exitCondition` (`java.lang.String`)

### `experience` (`io.casehub.api.view.ExperienceReplayView`)

### `failurePolicy` (`io.casehub.api.view.FailurePolicyView`)

### `governance` (`io.casehub.api.view.GovernanceView`)

### `invocationPolicy` (`io.casehub.api.view.SwarmInvocationPolicyView`)

### `judgment` (`io.casehub.api.view.JudgmentView`)

### `maxIterations` (`java.lang.Integer`)

### `name` (`java.lang.String`)

### `preFilterThreshold` (`java.lang.Integer`)

### `rootTask` (`io.casehub.api.view.TaskNodeView`)

### `routing` (`io.casehub.api.view.RoutingView`)

### `scope` (`io.casehub.api.view.DecisionScopeView`)

### `task` (`java.lang.String`)

### `termination` (`java.util.List<io.casehub.api.view.TerminationView>`)

### `topology` (`io.casehub.api.view.TopologyView`)

### `type` (`java.lang.String`)

## Constructors

### `public OrchestrationPatternView(java.lang.String category, java.lang.String type, java.lang.String name, java.lang.String description, java.lang.String task, java.util.List<io.casehub.api.view.AgentRefView> agents, io.casehub.api.view.FailurePolicyView failurePolicy, io.casehub.api.view.RoutingView routing, io.casehub.api.view.DecompositionView decomposition, io.casehub.api.view.ActivationView activation, io.casehub.api.view.AggregationView aggregation, java.util.List<io.casehub.api.view.TerminationView> termination, io.casehub.api.view.JudgmentView judgment, io.casehub.api.view.GovernanceView governance, java.lang.Integer maxIterations, java.lang.String exitCondition, java.util.List<io.casehub.api.view.BranchView> branches, io.casehub.api.view.TaskNodeView rootTask, java.lang.String coordinationModel, java.lang.Integer preFilterThreshold, io.casehub.api.view.ExperienceReplayView experience, io.casehub.api.view.SwarmInvocationPolicyView invocationPolicy, io.casehub.api.view.TopologyView topology, io.casehub.api.view.DecisionScopeView scope, io.casehub.api.view.CommunicationModeView communication)`

#### Parameters

- `category` (`java.lang.String`)
- `type` (`java.lang.String`)
- `name` (`java.lang.String`)
- `description` (`java.lang.String`)
- `task` (`java.lang.String`)
- `agents` (`java.util.List<io.casehub.api.view.AgentRefView>`)
- `failurePolicy` (`io.casehub.api.view.FailurePolicyView`)
- `routing` (`io.casehub.api.view.RoutingView`)
- `decomposition` (`io.casehub.api.view.DecompositionView`)
- `activation` (`io.casehub.api.view.ActivationView`)
- `aggregation` (`io.casehub.api.view.AggregationView`)
- `termination` (`java.util.List<io.casehub.api.view.TerminationView>`)
- `judgment` (`io.casehub.api.view.JudgmentView`)
- `governance` (`io.casehub.api.view.GovernanceView`)
- `maxIterations` (`java.lang.Integer`)
- `exitCondition` (`java.lang.String`)
- `branches` (`java.util.List<io.casehub.api.view.BranchView>`)
- `rootTask` (`io.casehub.api.view.TaskNodeView`)
- `coordinationModel` (`java.lang.String`)
- `preFilterThreshold` (`java.lang.Integer`)
- `experience` (`io.casehub.api.view.ExperienceReplayView`)
- `invocationPolicy` (`io.casehub.api.view.SwarmInvocationPolicyView`)
- `topology` (`io.casehub.api.view.TopologyView`)
- `scope` (`io.casehub.api.view.DecisionScopeView`)
- `communication` (`io.casehub.api.view.CommunicationModeView`)

## Methods

### `public io.casehub.api.view.ActivationView activation()`

### `public java.util.List<io.casehub.api.view.AgentRefView> agents()`

### `public io.casehub.api.view.AggregationView aggregation()`

### `public java.util.List<io.casehub.api.view.BranchView> branches()`

### `public java.lang.String category()`

### `public io.casehub.api.view.CommunicationModeView communication()`

### `public java.lang.String coordinationModel()`

### `public io.casehub.api.view.DecompositionView decomposition()`

### `public java.lang.String description()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public java.lang.String exitCondition()`

### `public io.casehub.api.view.ExperienceReplayView experience()`

### `public io.casehub.api.view.FailurePolicyView failurePolicy()`

### `public io.casehub.api.view.GovernanceView governance()`

### `public final int hashCode()`

### `public io.casehub.api.view.SwarmInvocationPolicyView invocationPolicy()`

### `public io.casehub.api.view.JudgmentView judgment()`

### `public java.lang.Integer maxIterations()`

### `public java.lang.String name()`

### `public java.lang.Integer preFilterThreshold()`

### `public io.casehub.api.view.TaskNodeView rootTask()`

### `public io.casehub.api.view.RoutingView routing()`

### `public io.casehub.api.view.DecisionScopeView scope()`

### `public java.lang.String task()`

### `public java.util.List<io.casehub.api.view.TerminationView> termination()`

### `public final java.lang.String toString()`

### `public io.casehub.api.view.TopologyView topology()`

### `public java.lang.String type()`
