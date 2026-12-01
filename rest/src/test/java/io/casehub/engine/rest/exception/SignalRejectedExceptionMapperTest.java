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

import io.casehub.api.model.SignalRejectedException;
import io.casehub.engine.rest.dto.ProblemDetail;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

class SignalRejectedExceptionMapperTest {

  private final SignalRejectedExceptionMapper mapper = new SignalRejectedExceptionMapper();

  @Test
  void mapsToConflict409() {
    Response response =
        mapper.toResponse(new SignalRejectedException("Case is in terminal state: COMPLETED"));

    assertThat(response.getStatus()).isEqualTo(409);

    ProblemDetail detail = (ProblemDetail) response.getEntity();
    assertThat(detail.title()).isEqualTo("Signal rejected");
    assertThat(detail.status()).isEqualTo(409);
    assertThat(detail.detail()).contains("COMPLETED");
  }
}
