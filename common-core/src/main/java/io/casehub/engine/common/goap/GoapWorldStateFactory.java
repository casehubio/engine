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
package io.casehub.engine.common.goap;

import com.fasterxml.jackson.databind.JsonNode;
import io.casehub.desiredstate.goal.resolver.goap.Condition;
import io.casehub.desiredstate.goal.resolver.goap.GoapWorldState;
import java.util.HashMap;
import java.util.Map;

public final class GoapWorldStateFactory {

  private GoapWorldStateFactory() {}

  public static GoapWorldState fromJsonNode(JsonNode workingLayer) {
    Map<String, Condition> conditions = new HashMap<>();
    workingLayer
        .fieldNames()
        .forEachRemaining(
            key -> {
              JsonNode value = workingLayer.get(key);
              if (value.isNull()) {
                return;
              } else if (value.isBoolean()) {
                conditions.put(key, Condition.fromBoolean(value.booleanValue()));
              } else {
                conditions.put(key, Condition.TRUE);
              }
            });
    return new GoapWorldState(conditions);
  }
}
