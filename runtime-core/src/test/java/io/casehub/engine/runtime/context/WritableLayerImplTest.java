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
package io.casehub.engine.runtime.context;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class WritableLayerImplTest {

  @Test
  void getPath_rootDot_returnsFullSnapshot() {
    var layer = new WritableLayerImpl("working");
    layer.set("name", "Alice");
    layer.set("age", 30);

    Object result = layer.getPath(".");
    assertThat(result).isInstanceOf(Map.class);
    @SuppressWarnings("unchecked")
    Map<String, Object> map = (Map<String, Object>) result;
    assertThat(map).containsEntry("name", "Alice");
    assertThat(map).containsEntry("age", 30);
  }

  @Test
  void getPath_emptyString_returnsFullSnapshot() {
    var layer = new WritableLayerImpl("working");
    layer.set("key", "value");

    Object result = layer.getPath("");
    assertThat(result).isInstanceOf(Map.class);
  }

  @Test
  void getPath_namedField_returnsFieldValue() {
    var layer = new WritableLayerImpl("working");
    layer.set("status", "OPEN");

    Object result = layer.getPath("status");
    assertThat(result).isEqualTo("OPEN");
  }

  @Test
  void getPath_nestedField_returnsNestedValue() {
    var layer = new WritableLayerImpl("working");
    layer.set("address", Map.of("city", "London"));

    Object result = layer.getPath("address.city");
    assertThat(result).isEqualTo("London");
  }
}
