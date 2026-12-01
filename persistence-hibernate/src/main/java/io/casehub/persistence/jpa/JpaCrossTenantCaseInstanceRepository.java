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
import io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.UUID;

/**
 * Blocking cross-tenant JPA {@link CrossTenantCaseInstanceRepository}. Direct EntityManager
 * implementation.
 */
@ApplicationScoped
public class JpaCrossTenantCaseInstanceRepository implements CrossTenantCaseInstanceRepository {

  private final EntityManager em;
  private final TenantContextManager tcm;

  @Inject
  JpaCrossTenantCaseInstanceRepository(EntityManager em, TenantContextManager tcm) {
    this.em = em;
    this.tcm = tcm;
  }

  @Override
  @Transactional
  public java.util.Optional<CaseInstance> findByUuid(UUID caseId) {
    tcm.setCrossTenantContext();
    List<CaseInstanceEntity> results =
        em.createQuery(
                "SELECT ci FROM CaseInstanceEntity ci JOIN FETCH ci.caseMetaModel"
                    + " WHERE ci.uuid = :uuid",
                CaseInstanceEntity.class)
            .setParameter("uuid", caseId)
            .getResultList();
    return results.isEmpty()
        ? java.util.Optional.empty()
        : java.util.Optional.of(fromEntity(results.get(0)));
  }

  @Override
  @Transactional
  public List<CaseInstance> findNonTerminal(int batchSize) {
    tcm.setCrossTenantContext();
    return em
        .createQuery(
            "SELECT ci FROM CaseInstanceEntity ci JOIN FETCH ci.caseMetaModel"
                + " WHERE ci.state NOT IN (:terminal)",
            CaseInstanceEntity.class)
        .setParameter("terminal", io.casehub.api.model.CaseStatus.terminalStatuses())
        .setMaxResults(batchSize)
        .getResultList()
        .stream()
        .map(CaseInstanceMapper::toModel)
        .toList();
  }

  private CaseInstance fromEntity(CaseInstanceEntity entity) {
    return CaseInstanceMapper.toModel(entity);
  }
}
