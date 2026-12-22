# io.casehub.api.engine.InterestSpace

**Package:** `io.casehub.api.engine`

**Kind:** `interface`

## Fields

### `NOOP` (`io.casehub.api.engine.InterestSpace`)

## Methods

### `public abstract void deregister(java.lang.String interestId)`

#### Parameters

- `interestId` (`java.lang.String`)

### `public abstract InterestLandscape landscape()`

### `public abstract java.util.List<InterestRegistration> mine()`

### `public abstract InterestRegistration register(InterestDeclaration interest)`

#### Parameters

- `interest` (`InterestDeclaration`)

### `public abstract boolean registerObserver(EnvironmentObserver observer)`

#### Parameters

- `observer` (`EnvironmentObserver`)
