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
package io.casehub.api.spi;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.mvel3.imperfect.Probability;

class RiskDecisionTest {

  @Test
  void autonomous_noArg_hasNullRiskProbability() {
    var decision = new RiskDecision.Autonomous();
    assertThat(decision.riskProbability()).isNull();
  }

  @Test
  void autonomous_withProbability_carriesScore() {
    var decision = new RiskDecision.Autonomous(Probability.probability(0.15));
    assertThat(decision.riskProbability().value()).isEqualTo(0.15);
  }

  @Test
  void gateRequired_sevenArg_hasNullRiskProbability() {
    var decision = new RiskDecision.GateRequired("risk", true, null, null, null, null, null);
    assertThat(decision.riskProbability()).isNull();
  }

  @Test
  void gateRequired_eightArg_carriesScore() {
    var decision =
        new RiskDecision.GateRequired(
            "risk", true, null, null, null, null, null, Probability.probability(0.85));
    assertThat(decision.riskProbability().value()).isEqualTo(0.85);
  }
}
