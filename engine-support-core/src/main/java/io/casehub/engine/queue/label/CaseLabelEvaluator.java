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
package io.casehub.engine.queue.label;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.api.model.CaseDefinition;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import io.casehub.engine.common.spi.CaseDefinitionRegistry;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.event.CaseLifecycleEvent;
import io.casehub.engine.queue.event.CaseQueueEvent;
import io.casehub.engine.queue.event.CaseQueueEventType;
import io.casehub.platform.api.label.LabelAction;
import io.casehub.platform.api.label.LabelRule;
import io.casehub.platform.api.view.SubjectViewEvent;
import io.casehub.platform.view.SubjectViewOrchestrator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.jboss.logging.Logger;

public class CaseLabelEvaluator {

  private static final Logger LOG = Logger.getLogger(CaseLabelEvaluator.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

  private final CaseDefinitionRegistry definitionRegistry;
  private final CaseInstanceRepository caseInstanceRepository;
  private final SubjectViewOrchestrator views;
  private final Consumer<CaseQueueEvent> queueEventConsumer;
  private final io.casehub.engine.common.spi.CaseMutationSubmitter caseMutationSubmitter;
  private final io.casehub.engine.queue.spi.CaseQueueEntryStore caseQueueEntryStore;

  public CaseLabelEvaluator(
      CaseDefinitionRegistry definitionRegistry,
      CaseInstanceRepository caseInstanceRepository,
      SubjectViewOrchestrator views,
      Consumer<CaseQueueEvent> queueEventConsumer,
      io.casehub.engine.common.spi.CaseMutationSubmitter caseMutationSubmitter,
      io.casehub.engine.queue.spi.CaseQueueEntryStore caseQueueEntryStore) {
    this.definitionRegistry = definitionRegistry;
    this.caseInstanceRepository = caseInstanceRepository;
    this.views = views;
    this.queueEventConsumer = queueEventConsumer;
    this.caseMutationSubmitter = caseMutationSubmitter;
    this.caseQueueEntryStore = caseQueueEntryStore;
  }

  public void onCaseLifecycle(CaseLifecycleEvent event) {
    UUID caseId = event.caseId();
    String tenancyId = event.tenancyId();

    java.util.Optional<CaseInstance> opt = caseInstanceRepository.findByUuid(caseId, tenancyId);
    if (opt.isEmpty()) {
      LOG.debugf(
          "CaseInstance not found for caseId=%s tenancyId=%s — skipping label evaluation",
          caseId, tenancyId);
      return;
    }
    CaseInstance instance = opt.get();
    boolean isTerminal = instance.getState() != null && instance.getState().isTerminal();

    if (isTerminal) {
      handleTerminal(caseId, tenancyId, instance);
      return;
    }

    caseMutationSubmitter.submit(
        new io.casehub.engine.common.internal.event.CaseMutation.Evaluation(
            caseId,
            tenancyId,
            ci -> {
              CaseMetaModel metaModel = ci.getCaseMetaModel();
              if (metaModel == null) {
                return;
              }
              CaseDefinition definition = definitionRegistry.getCaseDefinition(metaModel);
              if (definition == null) {
                return;
              }
              List<LabelRule> rules = definition.getLabelRules();
              if (rules.isEmpty()) {
                return;
              }

              Set<String> beforeLabels = new LinkedHashSet<>(ci.getLabels());

              com.fasterxml.jackson.databind.JsonNode contextNode =
                  ci.getCaseContext() != null
                      ? ci.getCaseContext()
                          .layer(io.casehub.api.context.ContextLayer.WORKING)
                          .asJsonNode()
                      : null;
              Map<String, Object> context =
                  contextNode != null ? MAPPER.convertValue(contextNode, MAP_TYPE) : Map.of();

              List<LabelAction> actions = LabelRule.evaluate(rules, context);
              Set<String> newLabels = new LinkedHashSet<>();
              for (LabelAction action : actions) {
                switch (action) {
                  case LabelAction.Add add -> newLabels.add(add.label());
                  case LabelAction.Remove remove -> newLabels.remove(remove.label());
                }
              }
              ci.setLabels(newLabels);

              if (!beforeLabels.equals(newLabels)) {
                caseInstanceRepository.updateLabels(caseId, tenancyId, newLabels);
                List<SubjectViewEvent> viewEvents =
                    views.evaluateAndTrack(caseId, tenancyId, newLabels);
                for (SubjectViewEvent ve : viewEvents) {
                  queueEventConsumer.accept(
                      new CaseQueueEvent(
                          ve.subjectId(),
                          ve.viewId(),
                          ve.viewName(),
                          CaseQueueEventType.from(ve.type()),
                          ve.tenancyId()));
                }
              }
            },
            null));
  }

  private void handleTerminal(UUID caseId, String tenancyId, CaseInstance instance) {
    Set<String> beforeLabels = new LinkedHashSet<>(instance.getLabels());
    if (!beforeLabels.isEmpty()) {
      caseInstanceRepository.updateLabels(caseId, tenancyId, Set.of());
    }

    List<SubjectViewEvent> viewEvents = views.evaluateAndTrack(caseId, tenancyId, Set.of());
    for (SubjectViewEvent ve : viewEvents) {
      queueEventConsumer.accept(
          new CaseQueueEvent(
              ve.subjectId(),
              ve.viewId(),
              ve.viewName(),
              CaseQueueEventType.from(ve.type()),
              ve.tenancyId()));
    }

    caseQueueEntryStore.deleteByCaseId(caseId);
  }
}
