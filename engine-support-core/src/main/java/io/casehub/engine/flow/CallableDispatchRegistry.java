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
package io.casehub.engine.flow;

import io.casehub.platform.api.handler.NamedHandlerRegistry;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public class CallableDispatchRegistry {

  private final NamedHandlerRegistry<CallableContext, CompletableFuture<Map<String, Object>>>
      registry = new NamedHandlerRegistry<>();

  // Not thread-safe for concurrent registration — callers must register sequentially (CDI startup)
  public void register(final String callName, final CallableDispatcher dispatcher) {
    if (registry.contains(callName)) {
      throw new IllegalStateException("Dispatcher already registered for: " + callName);
    }
    registry.register(callName, dispatcher);
  }

  public CallableDispatcher get(final String callName) {
    if (!registry.contains(callName)) {
      throw new UnsupportedOperationException(
          "No dispatcher registered for call name: " + callName);
    }
    return (instanceId, args) -> registry.dispatch(callName, new CallableContext(instanceId, args));
  }

  public CompletableFuture<Map<String, Object>> dispatch(
      final String callName, final CallableContext context) {
    if (!registry.contains(callName)) {
      throw new UnsupportedOperationException(
          "No dispatcher registered for call name: " + callName);
    }
    return registry.dispatch(callName, context);
  }

  public boolean canHandle(final String callName) {
    return registry.contains(callName);
  }
}
