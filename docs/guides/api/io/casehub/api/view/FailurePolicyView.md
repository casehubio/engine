# io.casehub.api.view.FailurePolicyView

**Package:** `io.casehub.api.view`

**Kind:** `record`

## Fields

### `agentRetry` (`io.casehub.api.view.AgentRetryView`)

### `onDeadlock` (`java.lang.String`)

### `onRoutingFailure` (`java.lang.String`)

### `replanPolicy` (`io.casehub.api.view.ReplanPolicyView`)

## Record Components

### `agentRetry` (`io.casehub.api.view.AgentRetryView`)

### `onDeadlock` (`java.lang.String`)

### `onRoutingFailure` (`java.lang.String`)

### `replanPolicy` (`io.casehub.api.view.ReplanPolicyView`)

## Constructors

### `public FailurePolicyView(java.lang.String onRoutingFailure, java.lang.String onDeadlock, io.casehub.api.view.AgentRetryView agentRetry, io.casehub.api.view.ReplanPolicyView replanPolicy)`

#### Parameters

- `onRoutingFailure` (`java.lang.String`)
- `onDeadlock` (`java.lang.String`)
- `agentRetry` (`io.casehub.api.view.AgentRetryView`)
- `replanPolicy` (`io.casehub.api.view.ReplanPolicyView`)

## Methods

### `public io.casehub.api.view.AgentRetryView agentRetry()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public final int hashCode()`

### `public java.lang.String onDeadlock()`

### `public java.lang.String onRoutingFailure()`

### `public io.casehub.api.view.ReplanPolicyView replanPolicy()`

### `public final java.lang.String toString()`
