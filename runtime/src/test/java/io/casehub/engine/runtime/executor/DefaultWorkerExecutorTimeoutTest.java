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
package io.casehub.engine.runtime.executor;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.api.model.WorkerContext;
import io.casehub.engine.common.internal.executor.ExecutionMetadata;
import io.casehub.engine.common.internal.executor.WorkerExecutor;
import io.casehub.platform.api.governance.ExecutionPolicy;
import io.casehub.worker.api.Capability;
import io.casehub.worker.api.Worker;
import io.casehub.worker.api.WorkerFunction;
import io.casehub.worker.api.WorkerOutcome;
import io.casehub.worker.api.WorkerResult;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class DefaultWorkerExecutorTimeoutTest {

  @Inject WorkerExecutor workerExecutor;

  @Test
  void timeout_produces_expired_outcome_not_exception() {
    WorkerFunction.Sync<?, ?> slowWorker =
        new WorkerFunction.Sync<>(
            Map.class,
            Map.class,
            (input, scope) -> {
              try {
                Thread.sleep(5000);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              return WorkerResult.of(Map.of("result", "late"));
            });

    WorkerContext context =
        new WorkerContext(
            "test-worker",
            UUID.randomUUID(),
            null,
            null,
            io.casehub.api.context.PropagationContext.createRoot(),
            null);

    Worker worker =
        new Worker(
            "test-worker",
            Set.of("cap"),
            slowWorker,
            new ExecutionPolicy(200, null, null),
            null,
            null);
    Capability capability = Capability.of("cap", "{}", "{}");
    var handlerResult =
        workerExecutor.execute(
            worker, capability, Map.of(), context, new ExecutionMetadata("test-worker", "hash-1"));

    WorkerResult<?> result = handlerResult.result();
    assertThat(result.outcome()).isInstanceOf(WorkerOutcome.Expired.class);
    assertThat(((WorkerOutcome.Expired<?>) result.outcome()).reason()).contains("timed out");
    assertThat(result.output()).isNull();
  }

  @SuppressWarnings("unchecked")
  @Test
  void outputProjection_appliedToResult() {
    WorkerFunction.Sync<?, ?> echoWorker =
        new WorkerFunction.Sync<>(
            Map.class,
            Map.class,
            (input, scope) -> WorkerResult.of(Map.of("greeting", "hello", "extra", "ignored")));

    WorkerContext context =
        new WorkerContext(
            "test-worker",
            UUID.randomUUID(),
            null,
            null,
            io.casehub.api.context.PropagationContext.createRoot(),
            null);

    Worker worker =
        new Worker(
            "test-worker",
            Set.of("cap"),
            echoWorker,
            new ExecutionPolicy(5000, null, null),
            null,
            null);
    Capability capability = Capability.of("cap", "{}", "{ result: .greeting }");
    var handlerResult =
        workerExecutor.execute(
            worker, capability, Map.of(), context, new ExecutionMetadata("test-worker", "hash-1"));

    WorkerResult<?> result = handlerResult.result();
    assertThat(result.outcome()).isInstanceOf(WorkerOutcome.Success.class);
    assertThat(result.output()).isNotNull();
    Map<String, Object> output = (Map<String, Object>) result.output();
    assertThat(output).containsKey("result");
    assertThat(output.get("result")).isEqualTo("hello");
    assertThat(output).doesNotContainKey("extra");
  }
}
