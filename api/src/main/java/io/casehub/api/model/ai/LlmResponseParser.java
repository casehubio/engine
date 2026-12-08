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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LlmResponseParser {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Pattern FENCE_PATTERN =
      Pattern.compile("```(?:\\w+)?\\s*\\n(.*?)\\n\\s*```", Pattern.DOTALL);

  private LlmResponseParser() {}

  public static String stripFences(String text) {
    if (text == null) return null;
    String trimmed = text.strip();
    Matcher m = FENCE_PATTERN.matcher(trimmed);
    if (m.find()) {
      return m.group(1).strip();
    }
    return trimmed;
  }

  public static JsonNode parseJson(String responseText, String context) {
    if (responseText == null || responseText.isEmpty()) {
      throw new AgentException(context + ": LLM returned empty response");
    }
    String cleaned = stripFences(responseText);
    try {
      return MAPPER.readTree(cleaned);
    } catch (Exception e) {
      throw new AgentException(context + ": LLM returned invalid JSON: " + responseText, e);
    }
  }
}
