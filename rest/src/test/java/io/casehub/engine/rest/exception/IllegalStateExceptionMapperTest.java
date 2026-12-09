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
package io.casehub.engine.rest.exception;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.api.engine.StateTransitionException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

class IllegalStateExceptionMapperTest {

  private final IllegalStateExceptionMapper mapper = new IllegalStateExceptionMapper();

  @Test
  void stateTransitionException_returns409() {
    Response response = mapper.toResponse(new StateTransitionException("Cannot cancel case"));

    assertThat(response.getStatus()).isEqualTo(409);
  }

  @Test
  void genericIllegalStateException_returns500() {
    Response response = mapper.toResponse(new IllegalStateException("something unexpected"));

    assertThat(response.getStatus()).isEqualTo(500);
  }

  @Test
  void nullMessageIllegalStateException_returns500() {
    Response response = mapper.toResponse(new IllegalStateException((String) null));

    assertThat(response.getStatus()).isEqualTo(500);
  }
}
