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

import io.casehub.api.model.ai.JqTransformer;
import io.serverlessworkflow.api.types.CallFunction;
import io.serverlessworkflow.api.types.Task;
import io.serverlessworkflow.api.types.TaskItem;
import io.serverlessworkflow.api.types.Workflow;
import java.util.List;
import java.util.Map;

public final class FlowDefinitionValidator {

  private FlowDefinitionValidator() {}

  public static void validate(Workflow workflow, CallableDispatchRegistry registry) {
    if (workflow.getDo() == null) return;
    validateTasks(workflow.getDo(), registry);
  }

  private static void validateTasks(List<TaskItem> tasks, CallableDispatchRegistry registry) {
    if (tasks == null) return;
    for (TaskItem item : tasks) {
      Task task = item.getTask();
      if (task == null) continue;

      if (task.getCallTask() != null && task.getCallTask().getCallFunction() != null) {
        validateCallFunction(task.getCallTask().getCallFunction(), registry);
      }
      if (task.getDoTask() != null && task.getDoTask().getDo() != null) {
        validateTasks(task.getDoTask().getDo(), registry);
      }
      if (task.getTryTask() != null) {
        if (task.getTryTask().getTry() != null) {
          validateTasks(task.getTryTask().getTry(), registry);
        }
      }
      if (task.getForTask() != null && task.getForTask().getDo() != null) {
        validateTasks(task.getForTask().getDo(), registry);
      }
      if (task.getForkTask() != null
          && task.getForkTask().getFork() != null
          && task.getForkTask().getFork().getBranches() != null) {
        for (var branch : task.getForkTask().getFork().getBranches()) {
          Task branchTask = branch.getTask();
          if (branchTask != null
              && branchTask.getCallTask() != null
              && branchTask.getCallTask().getCallFunction() != null) {
            validateCallFunction(branchTask.getCallTask().getCallFunction(), registry);
          }
        }
      }
    }
  }

  private static void validateCallFunction(CallFunction call, CallableDispatchRegistry registry) {
    String callName = call.getCall();
    if (callName != null && callName.startsWith("casehub:")) {
      if (!registry.canHandle(callName)) {
        throw new IllegalArgumentException(
            "Unknown casehub callable: "
                + callName
                + ". Registered dispatchers: casehub:dispatch, casehub:judgment, casehub:agent");
      }
      if (call.getWith() != null) {
        Map<String, Object> args = call.getWith().getAdditionalProperties();
        validateJqIfPresent(args, "inputProjection", callName);
        validateJqIfPresent(args, "outputProjection", callName);
      }
    }
  }

  private static void validateJqIfPresent(Map<String, Object> args, String key, String callName) {
    Object val = args.get(key);
    if (val instanceof String jqExpr && !jqExpr.isBlank()) {
      try {
        new JqTransformer(jqExpr);
      } catch (Exception e) {
        throw new IllegalArgumentException(
            "Invalid JQ expression for " + key + " in " + callName + ": " + jqExpr, e);
      }
    }
  }
}
