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
package io.casehub.engine.common.internal.jq;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.api.jq.SafeJqScope;
import java.util.ArrayList;
import java.util.List;
import net.thisptr.jackson.jq.JsonQuery;
import net.thisptr.jackson.jq.Scope;
import net.thisptr.jackson.jq.Versions;
import org.junit.jupiter.api.Test;

class SafeJqScopeTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  void env_builtin_is_blocked() throws Exception {
    Scope scope = SafeJqScope.create();
    JsonQuery query = JsonQuery.compile("env", Versions.JQ_1_6);
    List<JsonNode> out = new ArrayList<>();
    try {
      query.apply(scope, MAPPER.createObjectNode(), out::add);
    } catch (Exception e) {
      assertThat(e.getMessage()).contains("blocked");
      return;
    }
    assertThat(out).as("env must not return environment variables").isEmpty();
  }

  @Test
  void standard_builtins_still_work() throws Exception {
    Scope scope = SafeJqScope.create();
    JsonQuery query = JsonQuery.compile("{x: .a | length}", Versions.JQ_1_6);
    JsonNode input = MAPPER.readTree("{\"a\": [1,2,3]}");
    List<JsonNode> out = new ArrayList<>();
    query.apply(scope, input, out::add);
    assertThat(out).hasSize(1);
    assertThat(out.get(0).get("x").asInt()).isEqualTo(3);
  }

  @Test
  void debug_builtin_is_blocked() throws Exception {
    Scope scope = SafeJqScope.create();
    JsonQuery query = JsonQuery.compile(". | debug", Versions.JQ_1_6);
    List<JsonNode> out = new ArrayList<>();
    try {
      query.apply(scope, MAPPER.createObjectNode(), out::add);
    } catch (Exception e) {
      assertThat(e.getMessage()).contains("blocked");
      return;
    }
    assertThat(out).as("debug must not execute").isEmpty();
  }

  @Test
  void $ENV_is_not_accessible() throws Exception {
    Scope scope = SafeJqScope.create();
    JsonQuery query = JsonQuery.compile("$ENV", Versions.JQ_1_6);
    List<JsonNode> out = new ArrayList<>();
    try {
      query.apply(scope, MAPPER.createObjectNode(), out::add);
    } catch (Exception e) {
      // $ENV is a scope variable, not a function — jackson-jq reports "not defined"
      return;
    }
    assertThat(out).as("$ENV must not return environment variables").isEmpty();
  }
}
