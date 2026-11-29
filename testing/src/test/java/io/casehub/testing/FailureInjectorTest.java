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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FailureInjectorTest {

  private final FailureInjector injector = new FailureInjector();

  @BeforeEach
  void reset() {
    injector.reset();
  }

  @Test
  void unarmed_operation_does_not_throw() {
    assertThatCode(() -> injector.checkOrThrow("anything")).doesNotThrowAnyException();
  }

  @Test
  void failAlways_throws_on_first_call() {
    injector.failAlways("op");
    assertThatThrownBy(() -> injector.checkOrThrow("op"))
        .isInstanceOf(FailureInjectionException.class);
  }

  @Test
  void failAfter_allows_N_calls_then_throws() {
    injector.failAfter("op", 2);

    assertThatCode(() -> injector.checkOrThrow("op")).doesNotThrowAnyException();
    assertThatCode(() -> injector.checkOrThrow("op")).doesNotThrowAnyException();
    assertThatThrownBy(() -> injector.checkOrThrow("op"))
        .isInstanceOf(FailureInjectionException.class);
  }

  @Test
  void failAfter_continues_throwing_on_subsequent_calls() {
    injector.failAfter("op", 1);

    assertThatCode(() -> injector.checkOrThrow("op")).doesNotThrowAnyException();
    assertThatThrownBy(() -> injector.checkOrThrow("op"))
        .isInstanceOf(FailureInjectionException.class);
    assertThatThrownBy(() -> injector.checkOrThrow("op"))
        .isInstanceOf(FailureInjectionException.class);
  }

  @Test
  void custom_exception_is_thrown() {
    injector.failAlways("op", () -> new IllegalStateException("custom"));
    assertThatThrownBy(() -> injector.checkOrThrow("op"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("custom");
  }

  @Test
  void different_operations_are_independent() {
    injector.failAlways("op-a");

    assertThatCode(() -> injector.checkOrThrow("op-b")).doesNotThrowAnyException();
    assertThatThrownBy(() -> injector.checkOrThrow("op-a"))
        .isInstanceOf(FailureInjectionException.class);
  }

  @Test
  void reset_disarms_all() {
    injector.failAlways("op");
    injector.reset();
    assertThatCode(() -> injector.checkOrThrow("op")).doesNotThrowAnyException();
  }

  @Test
  void disarm_removes_single_operation() {
    injector.failAlways("op-a");
    injector.failAlways("op-b");
    injector.disarm("op-a");

    assertThatCode(() -> injector.checkOrThrow("op-a")).doesNotThrowAnyException();
    assertThatThrownBy(() -> injector.checkOrThrow("op-b"))
        .isInstanceOf(FailureInjectionException.class);
  }

  @Test
  void callCount_tracks_calls_since_arming() {
    injector.failAfter("op", 5);
    injector.checkOrThrow("op");
    injector.checkOrThrow("op");
    assertThat(injector.callCount("op")).isEqualTo(2);
  }

  @Test
  void callCount_returns_zero_for_unarmed_operation() {
    assertThat(injector.callCount("unknown")).isZero();
  }
}
