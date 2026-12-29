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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import org.junit.jupiter.api.Test;

class AgentInvocationTest {

  @Test
  void invokeReturnsTextFromChatModel() {
    var chatModel = new StubChatModel("hello world");
    var result = AgentInvocation.invoke(chatModel, "system", "user");
    assertEquals("hello world", result.text());
    assertNotNull(result.chatResponse());
  }

  @Test
  void invokeWithModelName() {
    var chatModel = new StubChatModel("response");
    var result = AgentInvocation.invoke(chatModel, "system", "user", "claude-sonnet-5-5");
    assertEquals("response", result.text());
  }

  @Test
  void invokeThrowsOnEmptyResponse() {
    var chatModel = new StubChatModel("");
    assertThrows(
        AgentException.class,
        () -> AgentInvocation.invoke(chatModel, "system", "user"));
  }
}
