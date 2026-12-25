# io.casehub.api.engine.routing.ImplementationRoutingStrategy

**Package:** `io.casehub.api.engine.routing`

**Kind:** `interface`

Selects which implementation(s) handle a capability when multiple bindings target the same
capability. Symmetric to `AgentRoutingStrategy` which selects which worker instance handles
a task.

<p>Refs casehubio/engine#476.

## Methods

### `public abstract io.casehub.api.engine.routing.ImplementationSelection select(io.casehub.api.engine.routing.ImplementationRoutingContext context, java.util.List<io.casehub.api.engine.routing.ImplementationCandidate> candidates)`

#### Parameters

- `context` (`io.casehub.api.engine.routing.ImplementationRoutingContext`)
- `candidates` (`java.util.List<io.casehub.api.engine.routing.ImplementationCandidate>`)
