# io.casehub.api.view.AgentRetryView

**Package:** `io.casehub.api.view`

**Kind:** `record`

## Fields

### `backoff` (`java.lang.String`)

### `backoffStrategy` (`java.lang.String`)

### `maxRetries` (`java.lang.Integer`)

### `onExhausted` (`java.lang.String`)

## Record Components

### `backoff` (`java.lang.String`)

### `backoffStrategy` (`java.lang.String`)

### `maxRetries` (`java.lang.Integer`)

### `onExhausted` (`java.lang.String`)

## Constructors

### `public AgentRetryView(java.lang.Integer maxRetries, java.lang.String backoff, java.lang.String backoffStrategy, java.lang.String onExhausted)`

#### Parameters

- `maxRetries` (`java.lang.Integer`)
- `backoff` (`java.lang.String`)
- `backoffStrategy` (`java.lang.String`)
- `onExhausted` (`java.lang.String`)

## Methods

### `public java.lang.String backoff()`

### `public java.lang.String backoffStrategy()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public final int hashCode()`

### `public java.lang.Integer maxRetries()`

### `public java.lang.String onExhausted()`

### `public final java.lang.String toString()`
