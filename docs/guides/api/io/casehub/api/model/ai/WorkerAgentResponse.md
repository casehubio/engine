# io.casehub.api.model.ai.WorkerAgentResponse

**Package:** `io.casehub.api.model.ai`

**Kind:** `record`

## Fields

### `chatResponse` (`dev.langchain4j.model.chat.response.ChatResponse`)

### `result` (`io.casehub.worker.api.WorkerResult<java.util.Map<java.lang.String,java.lang.Object>>`)

## Record Components

### `chatResponse` (`dev.langchain4j.model.chat.response.ChatResponse`)

### `result` (`io.casehub.worker.api.WorkerResult<java.util.Map<java.lang.String,java.lang.Object>>`)

## Constructors

### `public WorkerAgentResponse(io.casehub.worker.api.WorkerResult<java.util.Map<java.lang.String,java.lang.Object>> result, dev.langchain4j.model.chat.response.ChatResponse chatResponse)`

#### Parameters

- `result` (`io.casehub.worker.api.WorkerResult<java.util.Map<java.lang.String,java.lang.Object>>`)
- `chatResponse` (`dev.langchain4j.model.chat.response.ChatResponse`)

## Methods

### `public dev.langchain4j.model.chat.response.ChatResponse chatResponse()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public final int hashCode()`

### `public io.casehub.worker.api.WorkerResult<java.util.Map<java.lang.String,java.lang.Object>> result()`

### `public final java.lang.String toString()`
