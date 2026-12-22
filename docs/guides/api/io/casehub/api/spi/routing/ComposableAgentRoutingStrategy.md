# io.casehub.api.spi.routing.ComposableAgentRoutingStrategy

**Package:** `io.casehub.api.spi.routing`

**Kind:** `class`

## Fields

### `LOG` (`Logger`)

### `assembler` (`io.casehub.api.spi.routing.RoutingSignalAssembler`)

## Constructors

### `public ComposableAgentRoutingStrategy(io.casehub.api.spi.routing.RoutingSignalAssembler assembler)`

#### Parameters

- `assembler` (`io.casehub.api.spi.routing.RoutingSignalAssembler`)

## Methods

### `public java.lang.String id()`

### `private java.util.Map<java.lang.String,java.lang.Double> resolveWeights(AgentRoutingContext context, java.util.Set<java.lang.String> discoveredProviders)`

#### Parameters

- `context` (`AgentRoutingContext`)
- `discoveredProviders` (`java.util.Set<java.lang.String>`)

### `public RoutingResult select(AgentRoutingContext context, java.util.List<AgentCandidate> candidates)`

#### Parameters

- `context` (`AgentRoutingContext`)
- `candidates` (`java.util.List<AgentCandidate>`)
