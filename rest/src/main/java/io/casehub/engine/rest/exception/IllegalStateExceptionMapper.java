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

import io.casehub.engine.rest.dto.ProblemDetail;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

@Provider
public class IllegalStateExceptionMapper implements ExceptionMapper<IllegalStateException> {

  private static final org.jboss.logging.Logger LOG =
      org.jboss.logging.Logger.getLogger(IllegalStateExceptionMapper.class);

  @Override
  public Response toResponse(IllegalStateException exception) {
    if (isClientError(exception)) {
      return Response.status(400)
          .entity(new ProblemDetail("Bad request", 400, exception.getMessage()))
          .build();
    }
    LOG.error("Unhandled IllegalStateException in REST endpoint", exception);
    return Response.status(500)
        .entity(new ProblemDetail("Internal server error", 500, "An unexpected error occurred"))
        .build();
  }

  private static boolean isClientError(IllegalStateException e) {
    String msg = e.getMessage();
    if (msg == null) {
      return false;
    }
    return msg.startsWith("Invalid state transition")
        || msg.startsWith("Case is not in a valid state");
  }
}
