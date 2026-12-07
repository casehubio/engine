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
package io.casehub.api.jq;

import java.util.Set;
import net.thisptr.jackson.jq.BuiltinFunctionLoader;
import net.thisptr.jackson.jq.Scope;
import net.thisptr.jackson.jq.Versions;
import net.thisptr.jackson.jq.exception.JsonQueryException;

public final class SafeJqScope {

  private static final Set<String> BLOCKED_BUILTINS =
      Set.of(
          "env",
          "$ENV",
          "debug",
          "stderr",
          "input",
          "inputs",
          "builtins",
          "halt",
          "halt_error",
          "modulemeta");

  private SafeJqScope() {}

  public static Scope create() {
    Scope scope = Scope.newEmptyScope();
    BuiltinFunctionLoader.getInstance().loadFunctions(Versions.JQ_1_6, scope);
    for (String name : BLOCKED_BUILTINS) {
      for (int arity = 0; arity <= 3; arity++) {
        final String blockedName = name;
        scope.addFunction(
            blockedName,
            arity,
            (scope1, args, input, path, output, version) -> {
              throw new JsonQueryException(
                  "JQ builtin '" + blockedName + "' is blocked by security policy");
            });
      }
    }
    return scope;
  }
}
