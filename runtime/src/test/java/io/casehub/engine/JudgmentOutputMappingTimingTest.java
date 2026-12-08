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

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.casehub.api.engine.CaseHub;
import io.casehub.api.model.Binding;
import io.casehub.api.model.CaseDefinition;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.ContextChangeTrigger;
import io.casehub.api.model.Goal;
import io.casehub.api.model.GoalExpression;
import io.casehub.api.model.GoalKind;
import io.casehub.api.model.JudgmentTarget;
import io.casehub.engine.common.spi.JudgmentScheduleRequest;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class JudgmentOutputMappingTimingTest {

  @Inject VoteJudgmentCaseBean caseBean;
  @Inject CaseInstanceCache caseInstanceCache;

  @BeforeEach
  void reset() {
    RecordingJudgmentScheduler.events.clear();
  }

  @Test
  void outputMapping_must_not_fire_before_judgment_completes() {
    UUID caseId =
        caseBean.startCase(Map.of("proposal", "Build a new bridge", "estimatedCost", 3500));

    await()
        .atMost(5, TimeUnit.SECONDS)
        .untilAsserted(() -> assertThat(RecordingJudgmentScheduler.events).isNotEmpty());

    JudgmentScheduleRequest request = RecordingJudgmentScheduler.events.get(0);
    assertThat(request.bindingName()).isEqualTo("vote-judgment");

    org.awaitility.Awaitility.await()
        .during(200, java.util.concurrent.TimeUnit.MILLISECONDS)
        .atMost(1, java.util.concurrent.TimeUnit.SECONDS)
        .untilAsserted(
            () -> {
              CaseStatus s = caseInstanceCache.get(caseId).getState();
              assertThat(s)
                  .as(
                      "Case must remain RUNNING while judgment is pending — output mapping must NOT fire before completion")
                  .isEqualTo(CaseStatus.RUNNING);
              Object vote = caseInstanceCache.get(caseId).getCaseContext().get("vote");
              assertThat(vote).as("vote must be null until the judgment is completed").isNull();
            });
  }

  @ApplicationScoped
  static class VoteJudgmentCaseBean extends CaseHub {

    private final Goal voteCast =
        Goal.builder().name("vote-cast").kind(GoalKind.SUCCESS).condition(".vote != null").build();

    @Override
    public CaseDefinition getDefinition() {
      return CaseDefinition.builder()
          .namespace("test")
          .name("vote-judgment-timing")
          .version("1.0.0")
          .bindings(
              Binding.builder()
                  .name("vote-judgment")
                  .judgment(
                      JudgmentTarget.builder()
                          .prompt("Cast your vote")
                          .title("Vote")
                          .outputMapping("{ vote: . }")
                          .build())
                  .on(new ContextChangeTrigger(".proposal != null"))
                  .build())
          .goals(voteCast)
          .completion(GoalExpression.allOf(voteCast))
          .build();
    }
  }
}
