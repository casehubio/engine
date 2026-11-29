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
package io.casehub.testing;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Test-only failure-injection controller. Inject this bean and arm specific operations to throw on
 * the Nth call. When not armed, all checks are no-ops.
 *
 * <p>Usage in tests:
 *
 * <pre>{@code
 * @Inject FailureInjector injector;
 *
 * @BeforeEach void reset() { injector.reset(); }
 *
 * @Test void handler_faults_case_on_save_failure() {
 *     injector.failAfter("CaseInstanceRepository.save", 1);
 *     // first save succeeds, second throws
 *     UUID caseId = caseHubBean.startCase(context);
 *     // ... assert case is FAULTED
 * }
 * }</pre>
 *
 * <p>Refs casehubio/engine#1374.
 */
@ApplicationScoped
public class FailureInjector {

  private final ConcurrentHashMap<String, FailureSpec> specs = new ConcurrentHashMap<>();

  /**
   * Arm an operation to throw after {@code callsBeforeFailure} successful calls. The (N+1)th call
   * throws {@link FailureInjectionException}.
   */
  public void failAfter(String operation, int callsBeforeFailure) {
    failAfter(
        operation,
        callsBeforeFailure,
        () -> new FailureInjectionException("Injected failure on " + operation));
  }

  /**
   * Arm an operation to throw a custom exception after {@code callsBeforeFailure} successful calls.
   */
  public void failAfter(
      String operation, int callsBeforeFailure, Supplier<? extends RuntimeException> exception) {
    specs.put(operation, new FailureSpec(callsBeforeFailure, exception));
  }

  /** Arm an operation to throw on every call. */
  public void failAlways(String operation) {
    failAfter(operation, 0);
  }

  /** Arm an operation to throw a custom exception on every call. */
  public void failAlways(String operation, Supplier<? extends RuntimeException> exception) {
    failAfter(operation, 0, exception);
  }

  /**
   * Check whether this operation should throw. Called by instrumented test
   * repositories/dispatchers. No-op when the operation is not armed.
   */
  public void checkOrThrow(String operation) {
    FailureSpec spec = specs.get(operation);
    if (spec == null) {
      return;
    }
    int count = spec.callCount.getAndIncrement();
    if (count >= spec.callsBeforeFailure) {
      throw spec.exceptionFactory.get();
    }
  }

  /** Disarm all operations and reset counters. Call from {@code @BeforeEach}. */
  public void reset() {
    specs.clear();
  }

  /** Disarm a specific operation. */
  public void disarm(String operation) {
    specs.remove(operation);
  }

  /** Returns the number of times the operation has been called since arming. */
  public int callCount(String operation) {
    FailureSpec spec = specs.get(operation);
    return spec == null ? 0 : spec.callCount.get();
  }

  private record FailureSpec(
      int callsBeforeFailure,
      Supplier<? extends RuntimeException> exceptionFactory,
      AtomicInteger callCount) {
    FailureSpec(int callsBeforeFailure, Supplier<? extends RuntimeException> exceptionFactory) {
      this(callsBeforeFailure, exceptionFactory, new AtomicInteger(0));
    }
  }
}
