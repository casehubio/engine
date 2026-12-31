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
package io.casehub.persistence.jpa;

import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;

public final class CaseInstanceMapper {

  private CaseInstanceMapper() {}

  public static CaseInstance toModel(CaseInstanceEntity entity) {
    CaseInstance instance = new CaseInstance();
    instance.id = entity.id;
    instance.tenancyId = entity.tenancyId;
    instance.setVersion(entity.version);
    instance.setUuid(entity.uuid);
    instance.setState(entity.state);
    instance.setParentCaseId(entity.parentCaseId);
    instance.setParentPlanItemId(entity.parentPlanItemId);
    instance.setWaitingForWorkId(entity.waitingForWorkId);
    instance.setActorId(entity.actorId);
    instance.setCreatedAt(entity.createdAt);
    if (entity.caseMetaModel != null) {
      instance.setCaseMetaModel(toMetaModel(entity.caseMetaModel));
    }
    instance.setLabels(new LinkedHashSet<>(entity.labels));
    instance.setTypes(new LinkedHashSet<>(entity.types));
    if (entity.exchangeHeaders != null) {
      instance.setExchangeHeaders(new LinkedHashMap<>(entity.exchangeHeaders));
    }
    instance.setPendingActionGate(PendingActionGateMapper.fromJson(entity.pendingActionGate));
    instance.setContextSnapshot(entity.contextSnapshot);
    instance.setRawPropagationContextJson(entity.propagationContext);
    return instance;
  }

  static CaseMetaModel toMetaModel(CaseMetaModelEntity entity) {
    CaseMetaModel m = new CaseMetaModel();
    m.id = entity.id;
    m.tenancyId = entity.tenancyId;
    m.setName(entity.name);
    m.setNamespace(entity.namespace);
    m.setVersion(entity.version);
    m.setTitle(entity.title);
    m.setDsl(entity.dsl);
    m.setDefinition(entity.definition);
    m.setCreatedAt(entity.createdAt);
    return m;
  }
}
