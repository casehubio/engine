/*
 * Copyright 2026-Present The Case Hub Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.casehub.api.model.ai;

public record AgentInvocation(
    String text, dev.langchain4j.model.chat.response.ChatResponse chatResponse) {
  public static AgentInvocation invoke(
      dev.langchain4j.model.chat.ChatModel chatModel, String systemPrompt, String userPrompt) {
    return invoke(chatModel, systemPrompt, userPrompt, null);
  }

  public static AgentInvocation invoke(
      dev.langchain4j.model.chat.ChatModel chatModel,
      String systemPrompt,
      String userPrompt,
      String modelName) {
    var messages = new java.util.ArrayList<dev.langchain4j.data.message.ChatMessage>();
    if (systemPrompt != null && !systemPrompt.isBlank()) {
      messages.add(dev.langchain4j.data.message.SystemMessage.from(systemPrompt));
    }
    messages.add(dev.langchain4j.data.message.UserMessage.from(userPrompt));
    var requestBuilder =
        dev.langchain4j.model.chat.request.ChatRequest.builder().messages(messages);
    if (modelName != null) {
      requestBuilder.modelName(modelName);
    }
    var response = chatModel.chat(requestBuilder.build());
    String text = response.aiMessage().text();
    if (text == null || text.isBlank()) {
      throw new AgentException("Agent invocation returned empty response");
    }
    return new AgentInvocation(text, response);
  }
}
