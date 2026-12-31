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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jboss.logging.Logger;

public class ComposableAgentRoutingStrategy implements AgentRoutingStrategy {

  private static final Logger LOG = Logger.getLogger(ComposableAgentRoutingStrategy.class);
  private final RoutingSignalAssembler assembler;

  public ComposableAgentRoutingStrategy(RoutingSignalAssembler assembler) {
    this.assembler = assembler;
  }

  @Override
  public String id() {
    return "composable";
  }

  @Override
  public RoutingResult select(AgentRoutingContext context, List<AgentCandidate> candidates) {
    if (candidates.isEmpty()) {
      return RoutingResult.unresolvable("no candidates available");
    }

    CompositionMode mode = resolveMode(context);
    if (mode == CompositionMode.BLEND) {
      return selectBlend(context, candidates);
    }
    return selectCascade(context, candidates);
  }

  private CompositionMode resolveMode(AgentRoutingContext context) {
    if (context.compositionMode() != null) {
      return context.compositionMode();
    }
    return assembler.discoveredTiers().size() > 1 ? CompositionMode.CASCADE : CompositionMode.BLEND;
  }

  private RoutingResult selectBlend(AgentRoutingContext context, List<AgentCandidate> candidates) {
    Map<String, RoutingSignal> allSignals = assembler.assemble(context, candidates);
    return buildResult(context, candidates, allSignals, "blended", null);
  }

  private RoutingResult selectCascade(
      AgentRoutingContext context, List<AgentCandidate> candidates) {
    double threshold = context.cascadeThreshold() != null ? context.cascadeThreshold() : 0.8;
    Map<String, RoutingSignal> accumulated = new LinkedHashMap<>();
    RoutingTier[] tiers = RoutingTier.values();

    for (int i = 0; i < tiers.length; i++) {
      Map<String, RoutingSignal> tierSignals =
          assembler.assembleTier(context, candidates, tiers[i]);
      if (tierSignals.isEmpty()) {
        continue;
      }

      accumulated.putAll(tierSignals);

      BlendResult blend = blend(context, candidates, accumulated);
      if (blend.bestScore >= threshold) {
        List<String> skipped = new ArrayList<>();
        for (int j = i + 1; j < tiers.length; j++) {
          skipped.add(tiers[j].name().toLowerCase());
        }
        return buildResult(
            context,
            candidates,
            accumulated,
            tiers[i].name().toLowerCase(),
            skipped.isEmpty() ? null : skipped);
      }
    }

    return buildResult(context, candidates, accumulated, "blended", null);
  }

  private record BlendResult(
      Map<String, Double> scores,
      double bestScore,
      List<String> excludedReasons,
      EscalationReason escalationReason,
      String escalationRationale) {}

  private BlendResult blend(
      AgentRoutingContext context,
      List<AgentCandidate> candidates,
      Map<String, RoutingSignal> allSignals) {
    Map<String, Double> weights = resolveWeights(context, allSignals.keySet());
    Map<String, Double> scores = new LinkedHashMap<>();
    List<String> excludedReasons = new ArrayList<>();
    EscalationReason escalationReason = null;
    String escalationRationale = null;

    for (AgentCandidate candidate : candidates) {
      String workerId = candidate.workerId();
      boolean excluded = false;

      Map<String, Double> candidateScores = new LinkedHashMap<>();
      double totalWeight = 0.0;

      for (var entry : weights.entrySet()) {
        String providerId = entry.getKey();
        double weight = entry.getValue();
        RoutingSignal signal = allSignals.get(providerId);
        if (signal == null) {
          continue;
        }

        RoutingSignal.CandidateSignal cs = signal.candidates().get(workerId);
        if (cs == null) {
          continue;
        }

        switch (cs) {
          case RoutingSignal.CandidateSignal.Score s -> {
            candidateScores.put(providerId, s.value());
            totalWeight += weight;
          }
          case RoutingSignal.CandidateSignal.Exclude e -> {
            excluded = true;
            excludedReasons.add(workerId + ": " + e.reason());
          }
          case RoutingSignal.CandidateSignal.Escalate e -> {
            excluded = true;
            escalationReason = e.reason();
            escalationRationale = e.rationale();
          }
        }
        if (excluded) {
          break;
        }
      }

      if (excluded) {
        continue;
      }

      if (candidateScores.isEmpty()) {
        scores.put(workerId, 0.5);
      } else {
        double blended = 0.0;
        for (var scoreEntry : candidateScores.entrySet()) {
          double normalizedWeight = weights.get(scoreEntry.getKey()) / totalWeight;
          blended += scoreEntry.getValue() * normalizedWeight;
        }
        scores.put(workerId, blended);
      }
    }

    double bestScore = scores.values().stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
    return new BlendResult(
        scores, bestScore, excludedReasons, escalationReason, escalationRationale);
  }

  private RoutingResult buildResult(
      AgentRoutingContext context,
      List<AgentCandidate> candidates,
      Map<String, RoutingSignal> allSignals,
      String phase,
      List<String> skippedTiers) {
    BlendResult blend = blend(context, candidates, allSignals);

    if (blend.scores.isEmpty()) {
      if (blend.escalationReason != null) {
        return RoutingResult.escalate(
            context.capabilityName(), blend.escalationReason, blend.escalationRationale);
      }
      return RoutingResult.unresolvable(String.join("; ", blend.excludedReasons));
    }

    String bestWorkerId =
        blend.scores.entrySet().stream()
            .max(Map.Entry.comparingByValue())
            .map(Map.Entry::getKey)
            .orElseThrow();
    double bestScore = blend.scores.get(bestWorkerId);

    Map<String, Double> weights = resolveWeights(context, allSignals.keySet());
    String reason = "composable score %.3f from %d providers".formatted(bestScore, weights.size());
    var selected = new RoutingSelection.Candidate(bestWorkerId, bestScore, phase, reason);
    var alternatives =
        blend.scores.entrySet().stream()
            .filter(e -> !e.getKey().equals(bestWorkerId))
            .map(e -> new RoutingSelection.Candidate(e.getKey(), e.getValue(), phase, null))
            .toList();
    var routingSelection = new RoutingSelection(id(), selected, alternatives, skippedTiers);

    return RoutingResult.assigned(bestWorkerId, reason, routingSelection);
  }

  private Map<String, Double> resolveWeights(
      AgentRoutingContext context, Set<String> discoveredProviders) {
    Map<String, Double> perCase = context.routingSignalWeights();
    if (perCase != null && !perCase.isEmpty()) {
      return perCase;
    }
    Map<String, Double> equal = new LinkedHashMap<>();
    double w = discoveredProviders.isEmpty() ? 1.0 : 1.0 / discoveredProviders.size();
    for (String id : discoveredProviders) {
      equal.put(id, w);
    }
    return equal;
  }
}
