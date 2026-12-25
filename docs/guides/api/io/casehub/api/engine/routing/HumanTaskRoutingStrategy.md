# io.casehub.api.engine.routing.HumanTaskRoutingStrategy

**Package:** `io.casehub.api.engine.routing`

**Kind:** `interface`

Pluggable strategy for enriching humanTask candidate sets with historical data. Symmetric with
`AgentRoutingStrategy` — follows the routing strategy convention (engine#634): `select()` method, context/candidates separation, sealed result type.

<p>The strategy receives pre-resolved candidate groups/users and retrieved CBR experiences, and
returns an enriched or unchanged result. The default implementation (`NoOpHumanTaskRoutingStrategy`) returns `Unchanged`.

<p>Resolved via `StrategyResolver` from `CaseDefinition.getHumanTaskRouting()`.

## Methods

### `public abstract io.casehub.api.engine.routing.HumanTaskRoutingResult select(io.casehub.api.engine.routing.HumanTaskRoutingContext context, io.casehub.api.engine.routing.HumanTaskCandidates candidates)`

#### Parameters

- `context` (`io.casehub.api.engine.routing.HumanTaskRoutingContext`)
- `candidates` (`io.casehub.api.engine.routing.HumanTaskCandidates`)
