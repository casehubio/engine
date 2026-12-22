# io.casehub.api.engine.RuleSpace

**Package:** `io.casehub.api.engine`

**Kind:** `interface`

## Fields

### `NOOP` (`io.casehub.api.engine.RuleSpace`)

## Methods

### `public abstract void deregister(java.lang.String ruleId)`

#### Parameters

- `ruleId` (`java.lang.String`)

### `public abstract java.util.List<RuleFiring> lastFired()`

### `public abstract java.util.List<RuleRegistration> mine()`

### `public abstract RuleRegistration register(LocalRule rule)`

#### Parameters

- `rule` (`LocalRule`)
