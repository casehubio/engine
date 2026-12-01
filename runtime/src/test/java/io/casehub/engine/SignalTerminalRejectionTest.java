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
package io.casehub.engine;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.casehub.api.engine.CaseHub;
import io.casehub.api.engine.CaseHubRuntime;
import io.casehub.api.model.CaseDefinition;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.Goal;
import io.casehub.api.model.GoalExpression;
import io.casehub.api.model.GoalKind;
import io.casehub.api.model.SignalRejectedException;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

@QuarkusTest
public class SignalTerminalRejectionTest {

  @Inject SignalRejectionBean bean;
  @Inject CaseHubRuntime runtime;
  @Inject CaseInstanceCache caseInstanceCache;

  @Test
  void signalToCompletedCaseThrowsSignalRejectedException() {
    UUID caseId = bean.startCase(Map.of());

    await()
        .atMost(5, TimeUnit.SECONDS)
        .until(
            () -> {
              var instance = caseInstanceCache.get(caseId);
              return instance != null && instance.getState() == CaseStatus.RUNNING;
            });

    bean.signal(caseId, "done", true);

    await()
        .atMost(5, TimeUnit.SECONDS)
        .untilAsserted(
            () ->
                assertEquals(
                    CaseStatus.COMPLETED,
                    caseInstanceCache.get(caseId).getState(),
                    "Case must transition to COMPLETED when signal satisfies goal"));

    assertThatThrownBy(() -> bean.signal(caseId, "afterDone", "too-late"))
        .isInstanceOf(SignalRejectedException.class)
        .hasMessageContaining("terminal");
  }

  @Test
  void bulkSignalToCompletedCaseThrowsSignalRejectedException() {
    UUID caseId = bean.startCase(Map.of());

    await()
        .atMost(5, TimeUnit.SECONDS)
        .until(
            () -> {
              var instance = caseInstanceCache.get(caseId);
              return instance != null && instance.getState() == CaseStatus.RUNNING;
            });

    bean.signal(caseId, "done", true);

    await()
        .atMost(5, TimeUnit.SECONDS)
        .untilAsserted(
            () ->
                assertEquals(
                    CaseStatus.COMPLETED,
                    caseInstanceCache.get(caseId).getState(),
                    "Case must transition to COMPLETED when signal satisfies goal"));

    assertThatThrownBy(() -> runtime.signal(caseId, Map.of("x", "y")))
        .isInstanceOf(SignalRejectedException.class)
        .hasMessageContaining("terminal");
  }

  @ApplicationScoped
  public static class SignalRejectionBean extends CaseHub {

    private final Goal doneGoal =
        Goal.builder().name("done").condition(".done == true").kind(GoalKind.SUCCESS).build();

    @Override
    public CaseDefinition getDefinition() {
      return CaseDefinition.builder()
          .namespace("test-signal-rejection")
          .name("Signal Rejection Test")
          .version("1.0.0")
          .goals(doneGoal)
          .completion(GoalExpression.allOf(doneGoal))
          .build();
    }
  }
}
