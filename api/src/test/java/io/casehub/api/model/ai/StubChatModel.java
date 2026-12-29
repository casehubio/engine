package io.casehub.api.model.ai;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

public class StubChatModel implements ChatModel {

    private final String responseText;

    StubChatModel(String responseText) {
        this.responseText = responseText;
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        return ChatResponse.builder()
                .aiMessage(AiMessage.from(responseText))
                .build();
    }
}
