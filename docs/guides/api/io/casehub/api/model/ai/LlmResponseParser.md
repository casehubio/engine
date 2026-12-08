# io.casehub.api.model.ai.LlmResponseParser

**Package:** `io.casehub.api.model.ai`

**Kind:** `class`

## Fields

### `FENCE_PATTERN` (`java.util.regex.Pattern`)

### `MAPPER` (`ObjectMapper`)

## Constructors

### `private LlmResponseParser()`

## Methods

### `public static JsonNode parseJson(java.lang.String responseText, java.lang.String context)`

#### Parameters

- `responseText` (`java.lang.String`)
- `context` (`java.lang.String`)

### `public static java.lang.String stripFences(java.lang.String text)`

#### Parameters

- `text` (`java.lang.String`)
