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
package io.casehub.api.spi.routing;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.NullNode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ComposableAgentRoutingStrategyTest {

  @Test
  void singleProvider_selectsHighestScore() {
    var provider =
        testProvider(
            "workload",
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(0.8, "low load"),
                "agent-b", new RoutingSignal.CandidateSignal.Score(0.3, "high load")));
    var strategy = composable(provider);

    var result = strategy.select(ctx(null), List.of(candidate("agent-a"), candidate("agent-b")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
    assertThat(((RoutingResult.Selected) result).single().executorId()).isEqualTo("agent-a");
  }

  @Test
  void excludeRemovesCandidate() {
    var provider =
        testProvider(
            "trust",
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(0.9, "qualified"),
                "agent-b", new RoutingSignal.CandidateSignal.Exclude("phase 2b")));
    var strategy = composable(provider);

    var result = strategy.select(ctx(null), List.of(candidate("agent-a"), candidate("agent-b")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
    assertThat(((RoutingResult.Selected) result).single().executorId()).isEqualTo("agent-a");
  }

  @Test
  void allExcluded_returnsUnresolvable() {
    var provider =
        testProvider(
            "trust", Map.of("agent-a", new RoutingSignal.CandidateSignal.Exclude("phase 2b")));
    var strategy = composable(provider);

    var result = strategy.select(ctx(null), List.of(candidate("agent-a")));

    assertThat(result).isInstanceOf(RoutingResult.Unresolvable.class);
    assertThat(((RoutingResult.Unresolvable) result).reason()).contains("phase 2b");
  }

  @Test
  void escalateSignal_producesEscalatedResult() {
    var provider =
        testProvider(
            "trust",
            Map.of(
                "agent-a",
                new RoutingSignal.CandidateSignal.Escalate(
                    EscalationReason.NO_QUALIFIED_AGENT, "bootstrap only")));
    var strategy = composable(provider);

    var result = strategy.select(ctx(null), List.of(candidate("agent-a")));

    assertThat(result).isInstanceOf(RoutingResult.Escalated.class);
  }

  @Test
  void weightedBlending_twoProviders() {
    var p1 =
        testProvider(
            "trust",
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(0.2, null),
                "agent-b", new RoutingSignal.CandidateSignal.Score(0.9, null)));
    var p2 =
        testProvider(
            "workload",
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(1.0, null),
                "agent-b", new RoutingSignal.CandidateSignal.Score(0.1, null)));
    var strategy = composable(p1, p2);

    var result = strategy.select(ctx(null), List.of(candidate("agent-a"), candidate("agent-b")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
    assertThat(((RoutingResult.Selected) result).single().executorId()).isEqualTo("agent-a");
  }

  @Test
  void absentCandidate_weightRedistributed() {
    var p1 =
        testProvider(
            "trust",
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(0.8, null),
                "agent-b", new RoutingSignal.CandidateSignal.Score(0.7, null)));
    var p2 =
        testProvider(
            "personality", Map.of("agent-b", new RoutingSignal.CandidateSignal.Score(0.9, null)));
    var strategy = composable(p1, p2);

    var result = strategy.select(ctx(null), List.of(candidate("agent-a"), candidate("agent-b")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
  }

  @Test
  void allAbstain_neutralScore() {
    RoutingSignalProvider provider =
        new RoutingSignalProvider() {
          @Override
          public String id() {
            return "empty";
          }

          @Override
          public RoutingSignal evaluate(AgentRoutingContext c, List<AgentCandidate> e) {
            return null;
          }
        };
    var strategy = composable(provider);

    var result = strategy.select(ctx(null), List.of(candidate("agent-a")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
  }

  @Test
  void perCaseWeights_onlyNamedProvidersUsed() {
    var p1 =
        testProvider(
            "trust", Map.of("agent-a", new RoutingSignal.CandidateSignal.Score(0.1, null)));
    var p2 =
        testProvider(
            "workload", Map.of("agent-a", new RoutingSignal.CandidateSignal.Score(0.9, null)));
    var strategy = composable(p1, p2);

    var weights = Map.of("workload", 1.0);
    var result = strategy.select(ctx(weights), List.of(candidate("agent-a")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
    assertThat(((RoutingResult.Selected) result).single().reason()).contains("composable score");
  }

  @Test
  void emptyCandidates_returnsUnresolvable() {
    var strategy = composable();
    var result = strategy.select(ctx(null), List.of());
    assertThat(result).isInstanceOf(RoutingResult.Unresolvable.class);
  }

  @Test
  void mixedExcludeAndScore_excludedFiltered() {
    var provider =
        testProvider(
            "trust",
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(0.5, null),
                "agent-b", new RoutingSignal.CandidateSignal.Exclude("trust too low"),
                "agent-c", new RoutingSignal.CandidateSignal.Score(0.9, null)));
    var strategy = composable(provider);

    var result =
        strategy.select(
            ctx(null), List.of(candidate("agent-a"), candidate("agent-b"), candidate("agent-c")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
    assertThat(((RoutingResult.Selected) result).single().executorId()).isEqualTo("agent-c");
  }

  @Test
  void selected_carriesRoutingSelection() {
    var provider =
        testProvider(
            "trust",
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(0.9, "high trust"),
                "agent-b", new RoutingSignal.CandidateSignal.Score(0.4, "low trust")));
    var strategy = composable(provider);

    var result = strategy.select(ctx(null), List.of(candidate("agent-a"), candidate("agent-b")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
    RoutingSelection rs = ((RoutingResult.Selected) result).selectionContext();
    assertThat(rs).isNotNull();
    assertThat(rs.strategyId()).isEqualTo("composable");
    assertThat(rs.selected().workerId()).isEqualTo("agent-a");
    assertThat(rs.selected().score()).isEqualTo(0.9);
    assertThat(rs.alternatives()).hasSize(1);
    assertThat(rs.alternatives().getFirst().workerId()).isEqualTo("agent-b");
    assertThat(rs.alternatives().getFirst().score()).isEqualTo(0.4);
  }

  // --- helpers ---

  @Test
  void cascade_shortCircuitsWhenMechanicalExceedsThreshold() {
    var mechanical =
        tieredProvider(
            "workload",
            RoutingTier.MECHANICAL,
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(0.9, "low load"),
                "agent-b", new RoutingSignal.CandidateSignal.Score(0.3, "high load")));
    var llmInvoked = new boolean[] {false};
    var llm =
        new RoutingSignalProvider() {
          @Override
          public String id() {
            return "semantic";
          }

          @Override
          public RoutingTier tier() {
            return RoutingTier.LLM;
          }

          @Override
          public RoutingSignal evaluate(AgentRoutingContext c, List<AgentCandidate> e) {
            llmInvoked[0] = true;
            return new RoutingSignal(
                Map.of("agent-b", new RoutingSignal.CandidateSignal.Score(1.0, "perfect match")));
          }
        };
    var strategy = composable(mechanical, llm);

    var result =
        strategy.select(cascadeCtx(null, 0.8), List.of(candidate("agent-a"), candidate("agent-b")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
    assertThat(((RoutingResult.Selected) result).single().executorId()).isEqualTo("agent-a");
    assertThat(llmInvoked[0]).isFalse();

    RoutingSelection rs = ((RoutingResult.Selected) result).selectionContext();
    assertThat(rs.selected().phase()).isEqualTo("mechanical");
    assertThat(rs.skippedTiers()).containsExactly("llm");
  }

  @Test
  void cascade_fallsThroughToLlmWhenMechanicalBelowThreshold() {
    var mechanical =
        tieredProvider(
            "workload",
            RoutingTier.MECHANICAL,
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(0.5, "medium load"),
                "agent-b", new RoutingSignal.CandidateSignal.Score(0.4, "higher load")));
    var llm =
        tieredProvider(
            "semantic",
            RoutingTier.LLM,
            Map.of(
                "agent-a", new RoutingSignal.CandidateSignal.Score(0.3, "poor match"),
                "agent-b", new RoutingSignal.CandidateSignal.Score(0.95, "excellent match")));
    var strategy = composable(mechanical, llm);

    var result =
        strategy.select(cascadeCtx(null, 0.8), List.of(candidate("agent-a"), candidate("agent-b")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
    assertThat(((RoutingResult.Selected) result).single().executorId()).isEqualTo("agent-b");

    RoutingSelection rs = ((RoutingResult.Selected) result).selectionContext();
    assertThat(rs.skippedTiers()).isNull();
  }

  @Test
  void cascade_allNullMechanicalTierFallsThroughToLlm() {
    var mechanical =
        new RoutingSignalProvider() {
          @Override
          public String id() {
            return "workload";
          }

          @Override
          public RoutingSignal evaluate(AgentRoutingContext c, List<AgentCandidate> e) {
            return null;
          }
        };
    var llm =
        tieredProvider(
            "semantic",
            RoutingTier.LLM,
            Map.of("agent-a", new RoutingSignal.CandidateSignal.Score(0.9, "good match")));
    var strategy = composable(mechanical, llm);

    var result = strategy.select(cascadeCtx(null, 0.8), List.of(candidate("agent-a")));

    assertThat(result).isInstanceOf(RoutingResult.Selected.class);
    assertThat(((RoutingResult.Selected) result).single().executorId()).isEqualTo("agent-a");
  }

  @Test
  void explicitBlendEvaluatesAllTiersRegardlessOfScore() {
    var mechanical =
        tieredProvider(
            "workload",
            RoutingTier.MECHANICAL,
            Map.of("agent-a", new RoutingSignal.CandidateSignal.Score(0.95, "very low load")));
    var llmInvoked = new boolean[] {false};
    var llm =
        new RoutingSignalProvider() {
          @Override
          public String id() {
            return "semantic";
          }

          @Override
          public RoutingTier tier() {
            return RoutingTier.LLM;
          }

          @Override
          public RoutingSignal evaluate(AgentRoutingContext c, List<AgentCandidate> e) {
            llmInvoked[0] = true;
            return new RoutingSignal(
                Map.of("agent-a", new RoutingSignal.CandidateSignal.Score(0.9, "match")));
          }
        };
    var strategy = composable(mechanical, llm);

    strategy.select(cascadeCtx(CompositionMode.BLEND, null), List.of(candidate("agent-a")));

    assertThat(llmInvoked[0]).isTrue();
  }

  @Test
  void autoDetectsBlendWhenOnlyMechanicalTier() {
    var p1 =
        tieredProvider(
            "workload",
            RoutingTier.MECHANICAL,
            Map.of("agent-a", new RoutingSignal.CandidateSignal.Score(0.9, "x")));
    var p2 =
        tieredProvider(
            "trust",
            RoutingTier.MECHANICAL,
            Map.of("agent-a", new RoutingSignal.CandidateSignal.Score(0.8, "x")));
    var strategy = composable(p1, p2);

    var result = strategy.select(cascadeCtx(null, null), List.of(candidate("agent-a")));

    RoutingSelection rs = ((RoutingResult.Selected) result).selectionContext();
    assertThat(rs.selected().phase()).isEqualTo("blended");
    assertThat(rs.skippedTiers()).isNull();
  }

  private static ComposableAgentRoutingStrategy composable(RoutingSignalProvider... providers) {
    return new ComposableAgentRoutingStrategy(new RoutingSignalAssembler(List.of(providers)));
  }

  private static RoutingSignalProvider testProvider(
      String id, Map<String, RoutingSignal.CandidateSignal> signals) {
    return new RoutingSignalProvider() {
      @Override
      public String id() {
        return id;
      }

      @Override
      public RoutingSignal evaluate(AgentRoutingContext c, List<AgentCandidate> e) {
        return new RoutingSignal(signals);
      }
    };
  }

  private static AgentCandidate candidate(String workerId) {
    return new AgentCandidate(workerId, Set.of(), 0, AgentHealth.READY, null, null, null);
  }

  private static AgentRoutingContext ctx(Map<String, Double> weights) {
    return new AgentRoutingContext(
        UUID.randomUUID(),
        "test-capability",
        NullNode.getInstance(),
        "tenant-1",
        List.of(),
        null,
        weights,
        null,
        null);
  }

  private static RoutingSignalProvider tieredProvider(
      String id, RoutingTier tier, Map<String, RoutingSignal.CandidateSignal> signals) {
    return new RoutingSignalProvider() {
      @Override
      public String id() {
        return id;
      }

      @Override
      public RoutingTier tier() {
        return tier;
      }

      @Override
      public RoutingSignal evaluate(AgentRoutingContext c, List<AgentCandidate> e) {
        return new RoutingSignal(signals);
      }
    };
  }

  private static AgentRoutingContext cascadeCtx(CompositionMode mode, Double threshold) {
    return new AgentRoutingContext(
        UUID.randomUUID(),
        "test-capability",
        NullNode.getInstance(),
        "tenant-1",
        List.of(),
        null,
        null,
        mode,
        threshold);
  }
}
