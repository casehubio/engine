# io.casehub.api.model.ai.AgentInvocation

**Package:** `io.casehub.api.model.ai`

**Kind:** `record`

## Fields

### `chatResponse` (`dev.langchain4j.model.chat.response.ChatResponse`)

### `text` (`java.lang.String`)

## Record Components

### `chatResponse` (`dev.langchain4j.model.chat.response.ChatResponse`)

### `text` (`java.lang.String`)

## Constructors

### `public AgentInvocation(java.lang.String text, dev.langchain4j.model.chat.response.ChatResponse chatResponse)`

#### Parameters

- `text` (`java.lang.String`)
- `chatResponse` (`dev.langchain4j.model.chat.response.ChatResponse`)

## Methods

### `public dev.langchain4j.model.chat.response.ChatResponse chatResponse()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public final int hashCode()`

### `public static io.casehub.api.model.ai.AgentInvocation invoke(dev.langchain4j.model.chat.ChatModel chatModel, java.lang.String systemPrompt, java.lang.String userPrompt)`

#### Parameters

- `chatModel` (`dev.langchain4j.model.chat.ChatModel`)
- `systemPrompt` (`java.lang.String`)
- `userPrompt` (`java.lang.String`)

### `public static io.casehub.api.model.ai.AgentInvocation invoke(dev.langchain4j.model.chat.ChatModel chatModel, java.lang.String systemPrompt, java.lang.String userPrompt, java.lang.String modelName)`

#### Parameters

- `chatModel` (`dev.langchain4j.model.chat.ChatModel`)
- `systemPrompt` (`java.lang.String`)
- `userPrompt` (`java.lang.String`)
- `modelName` (`java.lang.String`)

### `public java.lang.String text()`

### `public final java.lang.String toString()`
