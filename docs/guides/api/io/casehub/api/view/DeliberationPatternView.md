# io.casehub.api.view.DeliberationPatternView

**Package:** `io.casehub.api.view`

**Kind:** `record`

## Fields

### `activation` (`io.casehub.api.view.ActivationView`)

### `agents` (`java.util.List<io.casehub.api.view.AgentRefView>`)

### `aggregation` (`io.casehub.api.view.AggregationView`)

### `category` (`java.lang.String`)

### `decomposition` (`io.casehub.api.view.DecompositionView`)

### `description` (`java.lang.String`)

### `failurePolicy` (`io.casehub.api.view.FailurePolicyView`)

### `governance` (`io.casehub.api.view.GovernanceView`)

### `judge` (`io.casehub.api.view.AgentRefView`)

### `judgment` (`io.casehub.api.view.JudgmentView`)

### `maxRounds` (`java.lang.Integer`)

### `name` (`java.lang.String`)

### `routing` (`io.casehub.api.view.RoutingView`)

### `task` (`java.lang.String`)

### `termination` (`java.util.List<io.casehub.api.view.TerminationView>`)

### `type` (`java.lang.String`)

## Record Components

### `activation` (`io.casehub.api.view.ActivationView`)

### `agents` (`java.util.List<io.casehub.api.view.AgentRefView>`)

### `aggregation` (`io.casehub.api.view.AggregationView`)

### `category` (`java.lang.String`)

### `decomposition` (`io.casehub.api.view.DecompositionView`)

### `description` (`java.lang.String`)

### `failurePolicy` (`io.casehub.api.view.FailurePolicyView`)

### `governance` (`io.casehub.api.view.GovernanceView`)

### `judge` (`io.casehub.api.view.AgentRefView`)

### `judgment` (`io.casehub.api.view.JudgmentView`)

### `maxRounds` (`java.lang.Integer`)

### `name` (`java.lang.String`)

### `routing` (`io.casehub.api.view.RoutingView`)

### `task` (`java.lang.String`)

### `termination` (`java.util.List<io.casehub.api.view.TerminationView>`)

### `type` (`java.lang.String`)

## Constructors

### `public DeliberationPatternView(java.lang.String category, java.lang.String type, java.lang.String name, java.lang.String description, java.lang.String task, java.util.List<io.casehub.api.view.AgentRefView> agents, io.casehub.api.view.FailurePolicyView failurePolicy, io.casehub.api.view.JudgmentView judgment, java.lang.Integer maxRounds, io.casehub.api.view.AgentRefView judge, io.casehub.api.view.RoutingView routing, io.casehub.api.view.DecompositionView decomposition, io.casehub.api.view.ActivationView activation, io.casehub.api.view.AggregationView aggregation, java.util.List<io.casehub.api.view.TerminationView> termination, io.casehub.api.view.GovernanceView governance)`

#### Parameters

- `category` (`java.lang.String`)
- `type` (`java.lang.String`)
- `name` (`java.lang.String`)
- `description` (`java.lang.String`)
- `task` (`java.lang.String`)
- `agents` (`java.util.List<io.casehub.api.view.AgentRefView>`)
- `failurePolicy` (`io.casehub.api.view.FailurePolicyView`)
- `judgment` (`io.casehub.api.view.JudgmentView`)
- `maxRounds` (`java.lang.Integer`)
- `judge` (`io.casehub.api.view.AgentRefView`)
- `routing` (`io.casehub.api.view.RoutingView`)
- `decomposition` (`io.casehub.api.view.DecompositionView`)
- `activation` (`io.casehub.api.view.ActivationView`)
- `aggregation` (`io.casehub.api.view.AggregationView`)
- `termination` (`java.util.List<io.casehub.api.view.TerminationView>`)
- `governance` (`io.casehub.api.view.GovernanceView`)

## Methods

### `public io.casehub.api.view.ActivationView activation()`

### `public java.util.List<io.casehub.api.view.AgentRefView> agents()`

### `public io.casehub.api.view.AggregationView aggregation()`

### `public java.lang.String category()`

### `public io.casehub.api.view.DecompositionView decomposition()`

### `public java.lang.String description()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public io.casehub.api.view.FailurePolicyView failurePolicy()`

### `public io.casehub.api.view.GovernanceView governance()`

### `public final int hashCode()`

### `public io.casehub.api.view.AgentRefView judge()`

### `public io.casehub.api.view.JudgmentView judgment()`

### `public java.lang.Integer maxRounds()`

### `public java.lang.String name()`

### `public io.casehub.api.view.RoutingView routing()`

### `public java.lang.String task()`

### `public java.util.List<io.casehub.api.view.TerminationView> termination()`

### `public final java.lang.String toString()`

### `public java.lang.String type()`
