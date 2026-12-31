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
package io.casehub.persistence.spring;

import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.query.CaseInstanceQuery;
import io.casehub.persistence.jpa.CaseInstanceEntity;
import io.casehub.persistence.jpa.CaseInstanceMapper;
import io.casehub.persistence.jpa.CaseMetaModelEntity;
import io.casehub.persistence.jpa.EventLogEntity;
import io.casehub.persistence.jpa.TenantContextManager;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SpringJpaCaseInstanceRepository implements CaseInstanceRepository {

  private final EntityManager em;
  private final TenantContextManager tcm;
  private final org.springframework.beans.factory.ObjectProvider<
          io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy>
      recoveryStrategy;

  SpringJpaCaseInstanceRepository(
      EntityManager em,
      TenantContextManager tcm,
      org.springframework.beans.factory.ObjectProvider<
              io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy>
          recoveryStrategy) {
    this.em = em;
    this.tcm = tcm;
    this.recoveryStrategy = recoveryStrategy;
  }

  @Override
  public CaseInstance save(CaseInstance instance, String tenancyId) {
    tcm.setTenantContext(tenancyId);
    CaseInstanceEntity entity = new CaseInstanceEntity();
    entity.tenancyId = tenancyId;
    entity.uuid = instance.getUuid();
    entity.state = instance.getState();
    entity.parentCaseId = instance.getParentCaseId();
    entity.parentPlanItemId = instance.getParentPlanItemId();
    entity.waitingForWorkId = instance.getWaitingForWorkId();
    entity.actorId = instance.getActorId();
    entity.createdAt =
        (instance.getCreatedAt() != null ? instance.getCreatedAt() : Instant.now())
            .truncatedTo(ChronoUnit.MICROS);
    entity.labels = new LinkedHashSet<>(instance.getLabels());
    entity.types = new LinkedHashSet<>(instance.getTypes());
    entity.exchangeHeaders =
        instance.getExchangeHeaders().isEmpty()
            ? null
            : new java.util.LinkedHashMap<>(instance.getExchangeHeaders());
    entity.contextSnapshot = instance.getContextSnapshot();
    entity.propagationContext = instance.getRawPropagationContextJson();
    if (instance.getCaseMetaModel() != null) {
      entity.caseMetaModel =
          em.getReference(CaseMetaModelEntity.class, instance.getCaseMetaModel().getId());
    }
    em.persist(entity);
    em.flush();
    instance.id = entity.id;
    instance.tenancyId = tenancyId;
    instance.setVersion(entity.version);
    return instance;
  }

  @Override
  public CaseInstance update(CaseInstance instance, String tenancyId) {
    tcm.setTenantContext(tenancyId);
    CaseInstanceEntity entity =
        em.createQuery(
                "SELECT ci FROM CaseInstanceEntity ci WHERE ci.id = :id AND ci.tenancyId = :tid",
                CaseInstanceEntity.class)
            .setParameter("id", instance.id)
            .setParameter("tid", tenancyId)
            .getSingleResult();
    if (instance.getVersion() != entity.version) {
      throw new io.casehub.engine.common.spi.StaleVersionException(
          instance.getUuid(), instance.getVersion(), entity.version);
    }
    entity.state = instance.getState();
    entity.parentCaseId = instance.getParentCaseId();
    entity.parentPlanItemId = instance.getParentPlanItemId();
    entity.waitingForWorkId = instance.getWaitingForWorkId();
    entity.labels = new LinkedHashSet<>(instance.getLabels());
    entity.types = new LinkedHashSet<>(instance.getTypes());
    entity.exchangeHeaders =
        instance.getExchangeHeaders().isEmpty()
            ? null
            : new java.util.LinkedHashMap<>(instance.getExchangeHeaders());
    entity.pendingActionGate = PendingActionGateMapper.toJson(instance.getPendingActionGate());
    entity.contextSnapshot = instance.getContextSnapshot();
    entity.propagationContext = instance.getRawPropagationContextJson();
    em.flush();
    instance.setVersion(entity.version);
    return instance;
  }

  @Override
  public void updateLabels(UUID caseId, String tenancyId, java.util.Set<String> labels) {
    tcm.setTenantContext(tenancyId);
    List<CaseInstanceEntity> results =
        em.createQuery(
                "SELECT ci FROM CaseInstanceEntity ci WHERE ci.uuid = :uuid AND ci.tenancyId = :tid",
                CaseInstanceEntity.class)
            .setParameter("uuid", caseId)
            .setParameter("tid", tenancyId)
            .getResultList();
    if (results.isEmpty()) {
      return;
    }
    CaseInstanceEntity entity = results.get(0);
    entity.labels = new LinkedHashSet<>(labels);
  }

  @Override
  public java.util.Optional<CaseInstance> findByUuid(UUID uuid, String tenancyId) {
    tcm.setTenantContext(tenancyId);
    List<CaseInstanceEntity> results =
        em.createQuery(
                "SELECT ci FROM CaseInstanceEntity ci JOIN FETCH ci.caseMetaModel"
                    + " WHERE ci.uuid = :uuid AND ci.tenancyId = :tid",
                CaseInstanceEntity.class)
            .setParameter("uuid", uuid)
            .setParameter("tid", tenancyId)
            .getResultList();
    return results.isEmpty()
        ? java.util.Optional.empty()
        : java.util.Optional.of(fromEntity(results.get(0)));
  }

  @Override
  public void updateStateAndAppendEvent(
      CaseInstance instance, EventLog eventLog, String tenancyId) {
    tcm.setTenantContext(tenancyId);
    CaseInstanceEntity entity =
        em.createQuery(
                "SELECT ci FROM CaseInstanceEntity ci WHERE ci.id = :id AND ci.tenancyId = :tid",
                CaseInstanceEntity.class)
            .setParameter("id", instance.id)
            .setParameter("tid", tenancyId)
            .getSingleResult();
    if (instance.getVersion() != entity.version) {
      throw new io.casehub.engine.common.spi.StaleVersionException(
          instance.getUuid(), instance.getVersion(), entity.version);
    }
    entity.state = instance.getState();
    entity.parentCaseId = instance.getParentCaseId();
    entity.parentPlanItemId = instance.getParentPlanItemId();
    entity.waitingForWorkId = instance.getWaitingForWorkId();
    entity.pendingActionGate = PendingActionGateMapper.toJson(instance.getPendingActionGate());
    var strategy = recoveryStrategy.getIfAvailable();
    if (strategy != null && instance.getCaseContext() != null) {
      strategy.onContextChanged(instance, instance.getCaseContext());
    }
    entity.contextSnapshot = instance.getContextSnapshot();
    entity.propagationContext = instance.getRawPropagationContextJson();
    em.merge(entity);

    EventLogEntity logEntity = new EventLogEntity();
    logEntity.tenancyId = tenancyId;
    logEntity.caseId = eventLog.getCaseId();
    logEntity.eventType = eventLog.getEventType();
    logEntity.streamType = eventLog.getStreamType();
    logEntity.workerId = eventLog.getWorkerId();
    logEntity.timestamp = eventLog.getTimestamp();
    logEntity.payload = eventLog.getPayload();
    logEntity.metadata = eventLog.getMetadata();
    em.persist(logEntity);
    em.flush();
    instance.setVersion(entity.version);
    eventLog.id = logEntity.id;
    eventLog.setSeq(logEntity.seq);
  }

  @Override
  public List<CaseInstance> findByStatus(CaseStatus status, String tenancyId) {
    tcm.setTenantContext(tenancyId);
    return em
        .createQuery(
            "SELECT ci FROM CaseInstanceEntity ci JOIN FETCH ci.caseMetaModel"
                + " WHERE ci.state = :status AND ci.tenancyId = :tid",
            CaseInstanceEntity.class)
        .setParameter("status", status)
        .setParameter("tid", tenancyId)
        .getResultList()
        .stream()
        .map(this::fromEntity)
        .toList();
  }

  @Override
  public List<CaseInstance> findAll(String tenancyId) {
    tcm.setTenantContext(tenancyId);
    return em
        .createQuery(
            "SELECT ci FROM CaseInstanceEntity ci JOIN FETCH ci.caseMetaModel"
                + " WHERE ci.tenancyId = :tid",
            CaseInstanceEntity.class)
        .setParameter("tid", tenancyId)
        .getResultList()
        .stream()
        .map(this::fromEntity)
        .toList();
  }

  @Override
  public List<CaseInstance> findByNamespaceAndName(
      String namespace, String name, String tenancyId) {
    tcm.setTenantContext(tenancyId);
    return em
        .createQuery(
            "SELECT ci FROM CaseInstanceEntity ci JOIN FETCH ci.caseMetaModel m"
                + " WHERE m.namespace = :ns AND m.name = :name AND ci.tenancyId = :tid",
            CaseInstanceEntity.class)
        .setParameter("ns", namespace)
        .setParameter("name", name)
        .setParameter("tid", tenancyId)
        .getResultList()
        .stream()
        .map(this::fromEntity)
        .toList();
  }

  @Override
  public List<CaseInstance> query(CaseInstanceQuery query, String tenancyId) {
    tcm.setTenantContext(tenancyId);
    StringBuilder hql =
        new StringBuilder("SELECT ci FROM CaseInstanceEntity ci WHERE ci.tenancyId = :tid");
    java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();
    params.put("tid", tenancyId);
    if (query.status() != null) {
      hql.append(" AND ci.state = :status");
      params.put("status", query.status());
    }
    if (query.namespace() != null) {
      hql.append(" AND ci.caseMetaModel.namespace = :ns");
      params.put("ns", query.namespace());
    }
    if (query.name() != null) {
      hql.append(" AND ci.caseMetaModel.name = :name");
      params.put("name", query.name());
    }
    if (query.query() != null) {
      hql.append(" AND (ci.caseMetaModel.namespace LIKE :q OR ci.caseMetaModel.name LIKE :q)");
      params.put("q", "%" + query.query() + "%");
    }
    var typedQuery = em.createQuery(hql.toString(), CaseInstanceEntity.class);
    params.forEach(typedQuery::setParameter);
    typedQuery.setFirstResult(query.page() * query.size());
    typedQuery.setMaxResults(query.size());
    return typedQuery.getResultList().stream().map(this::fromEntity).toList();
  }

  @Override
  public long count(CaseInstanceQuery query, String tenancyId) {
    tcm.setTenantContext(tenancyId);
    StringBuilder hql =
        new StringBuilder("SELECT COUNT(ci) FROM CaseInstanceEntity ci WHERE ci.tenancyId = :tid");
    java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();
    params.put("tid", tenancyId);
    if (query.status() != null) {
      hql.append(" AND ci.state = :status");
      params.put("status", query.status());
    }
    if (query.namespace() != null) {
      hql.append(" AND ci.caseMetaModel.namespace = :ns");
      params.put("ns", query.namespace());
    }
    if (query.name() != null) {
      hql.append(" AND ci.caseMetaModel.name = :name");
      params.put("name", query.name());
    }
    if (query.query() != null) {
      hql.append(" AND (ci.caseMetaModel.namespace LIKE :q OR ci.caseMetaModel.name LIKE :q)");
      params.put("q", "%" + query.query() + "%");
    }
    var typedQuery = em.createQuery(hql.toString(), Long.class);
    params.forEach(typedQuery::setParameter);
    return typedQuery.getSingleResult();
  }

  private CaseInstance fromEntity(CaseInstanceEntity entity) {
    return CaseInstanceMapper.toModel(entity);
  }
}
