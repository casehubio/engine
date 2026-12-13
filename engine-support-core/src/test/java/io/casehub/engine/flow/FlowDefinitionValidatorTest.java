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

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.serverlessworkflow.api.types.CallFunction;
import io.serverlessworkflow.api.types.CallTask;
import io.serverlessworkflow.api.types.Document;
import io.serverlessworkflow.api.types.FunctionArguments;
import io.serverlessworkflow.api.types.Task;
import io.serverlessworkflow.api.types.TaskItem;
import io.serverlessworkflow.api.types.Workflow;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FlowDefinitionValidatorTest {

  private CallableDispatchRegistry registry;

  @BeforeEach
  void setUp() {
    registry = new CallableDispatchRegistry();
    registry.register(
        "casehub:dispatch", (id, args) -> CompletableFuture.completedFuture(Map.of()));
    registry.register(
        "casehub:judgment", (id, args) -> CompletableFuture.completedFuture(Map.of()));
    registry.register("casehub:agent", (id, args) -> CompletableFuture.completedFuture(Map.of()));
  }

  private static Workflow workflowWithCall(String callName) {
    var call = new CallFunction().withCall(callName);
    var callTask = new CallTask().withCallFunction(call);
    var task = new Task().withCallTask(callTask);
    var item = new TaskItem("step1", task);
    var doc =
        new Document().withDsl("1.0.0").withNamespace("test").withName("test").withVersion("1.0.0");
    return new Workflow(doc, new ArrayList<>(List.of(item)));
  }

  private static Workflow workflowWithCallAndArgs(String callName, String argKey, String argValue) {
    var args = new FunctionArguments().withAdditionalProperty(argKey, argValue);
    var call = new CallFunction().withCall(callName).withWith(args);
    var callTask = new CallTask().withCallFunction(call);
    var task = new Task().withCallTask(callTask);
    var item = new TaskItem("step1", task);
    var doc =
        new Document().withDsl("1.0.0").withNamespace("test").withName("test").withVersion("1.0.0");
    return new Workflow(doc, new ArrayList<>(List.of(item)));
  }

  @Test
  void rejects_unknown_casehub_call_name() {
    Workflow workflow = workflowWithCall("casehub:typo");

    assertThatThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("casehub:typo");
  }

  @Test
  void accepts_valid_casehub_dispatch() {
    Workflow workflow = workflowWithCall("casehub:dispatch");

    assertThatNoException().isThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry));
  }

  @Test
  void accepts_valid_casehub_judgment() {
    Workflow workflow = workflowWithCall("casehub:judgment");

    assertThatNoException().isThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry));
  }

  @Test
  void accepts_valid_casehub_agent() {
    Workflow workflow = workflowWithCall("casehub:agent");

    assertThatNoException().isThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry));
  }

  @Test
  void ignores_non_casehub_call_names() {
    Workflow workflow = workflowWithCall("http");

    assertThatNoException().isThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry));
  }

  @Test
  void rejects_invalid_jq_inputProjection() {
    Workflow workflow =
        workflowWithCallAndArgs("casehub:agent", "inputProjection", "invalid jq [[[");

    assertThatThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("JQ")
        .hasMessageContaining("inputProjection");
  }

  @Test
  void accepts_valid_jq_inputProjection() {
    Workflow workflow = workflowWithCallAndArgs("casehub:agent", "inputProjection", ".subject");

    assertThatNoException().isThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry));
  }

  @Test
  void accepts_null_do_list() {
    var doc =
        new Document().withDsl("1.0.0").withNamespace("test").withName("test").withVersion("1.0.0");
    var workflow = new Workflow(doc, null);

    assertThatNoException().isThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry));
  }
}
