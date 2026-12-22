# io.casehub.api.spi.CaseEventRequest

**Package:** `io.casehub.api.spi`

**Kind:** `record`

## Fields

### `caseId` (`java.util.UUID`)

### `metadata` (`JsonNode`)

### `payload` (`JsonNode`)

### `stream` (`EventStreamType`)

### `tenancyId` (`java.lang.String`)

### `type` (`CaseHubEventType`)

### `workerId` (`java.lang.String`)

## Record Components

### `caseId` (`java.util.UUID`)

### `metadata` (`JsonNode`)

### `payload` (`JsonNode`)

### `stream` (`EventStreamType`)

### `tenancyId` (`java.lang.String`)

### `type` (`CaseHubEventType`)

### `workerId` (`java.lang.String`)

## Constructors

### `public CaseEventRequest(java.util.UUID caseId, CaseHubEventType type, EventStreamType stream, java.lang.String workerId, java.lang.String tenancyId, JsonNode payload, JsonNode metadata)`

#### Parameters

- `caseId` (`java.util.UUID`)
- `type` (`CaseHubEventType`)
- `stream` (`EventStreamType`)
- `workerId` (`java.lang.String`)
- `tenancyId` (`java.lang.String`)
- `payload` (`JsonNode`)
- `metadata` (`JsonNode`)

## Methods

### `public java.util.UUID caseId()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public final int hashCode()`

### `public JsonNode metadata()`

### `public JsonNode payload()`

### `public EventStreamType stream()`

### `public java.lang.String tenancyId()`

### `public final java.lang.String toString()`

### `public CaseHubEventType type()`

### `public java.lang.String workerId()`
