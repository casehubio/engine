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
package io.casehub.engine.persistence.memory;

import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.common.spi.StaleVersionException;
import io.casehub.engine.common.spi.query.CaseInstanceQuery;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * In-memory blocking {@link CaseInstanceRepository} for engine unit tests. Also implements {@link
 * CrossTenantCaseInstanceRepository} for recovery service testing. Canonical implementation —
 * {@link InMemoryReactiveCaseInstanceRepository} delegates to this.
 */
public class InMemoryCaseInstanceRepository
    implements CaseInstanceRepository,
        CrossTenantCaseInstanceRepository,
        io.casehub.engine.common.spi.Resettable {

  private final AtomicLong idSeq = new AtomicLong(0);
  private final ConcurrentHashMap<UUID, CaseInstance> store = new ConcurrentHashMap<>();
  private final ReentrantReadWriteLock rwLock = new ReentrantReadWriteLock();
  private final EventLogRepository eventLogRepository;
  private io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy recoveryStrategy;

  public void setRecoveryStrategy(
      io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy strategy) {
    this.recoveryStrategy = strategy;
  }

  public InMemoryCaseInstanceRepository(EventLogRepository eventLogRepository) {
    this.eventLogRepository = eventLogRepository;
  }

  @Override
  public CaseInstance save(CaseInstance instance, String tenancyId) {
    rwLock.writeLock().lock();
    try {
      if (instance.id == null) {
        instance.id = idSeq.incrementAndGet();
      }
      if (recoveryStrategy != null && instance.getCaseContext() != null) {
        recoveryStrategy.onContextChanged(instance, instance.getCaseContext());
      }
      instance.tenancyId = tenancyId;
      instance.setVersion(1L);
      store.put(instance.getUuid(), instance.deepCopy());
      return instance;
    } finally {
      rwLock.writeLock().unlock();
    }
  }

  @Override
  public CaseInstance update(CaseInstance instance, String tenancyId) {
    rwLock.writeLock().lock();
    try {
      CaseInstance existing = store.get(instance.getUuid());
      if (existing == null || !tenancyId.equals(existing.tenancyId)) {
        throw new IllegalStateException(
            "CaseInstance not found or wrong tenant: " + instance.getUuid());
      }
      if (instance.getVersion() != existing.getVersion()) {
        throw new StaleVersionException(
            instance.getUuid(), instance.getVersion(), existing.getVersion());
      }
      instance.setVersion(instance.getVersion() + 1);
      store.put(instance.getUuid(), instance.deepCopy());
      return instance;
    } finally {
      rwLock.writeLock().unlock();
    }
  }

  @Override
  public void updateLabels(UUID caseId, String tenancyId, java.util.Set<String> labels) {
    rwLock.writeLock().lock();
    try {
      CaseInstance existing = store.get(caseId);
      if (existing == null || !tenancyId.equals(existing.tenancyId)) {
        return;
      }
      existing.setLabels(
          labels instanceof java.util.LinkedHashSet
              ? labels
              : new java.util.LinkedHashSet<>(labels));
    } finally {
      rwLock.writeLock().unlock();
    }
  }

  @Override
  public java.util.Optional<CaseInstance> findByUuid(UUID uuid, String tenancyId) {
    rwLock.readLock().lock();
    try {
      CaseInstance instance = store.get(uuid);
      if (instance != null && !tenancyId.equals(instance.tenancyId)) {
        return java.util.Optional.empty();
      }
      return java.util.Optional.ofNullable(instance != null ? instance.deepCopy() : null);
    } finally {
      rwLock.readLock().unlock();
    }
  }

  @Override
  public java.util.Optional<CaseInstance> findByUuid(UUID uuid) {
    rwLock.readLock().lock();
    try {
      CaseInstance ci = store.get(uuid);
      return java.util.Optional.ofNullable(ci != null ? ci.deepCopy() : null);
    } finally {
      rwLock.readLock().unlock();
    }
  }

  @Override
  public void updateStateAndAppendEvent(
      CaseInstance instance, EventLog eventLog, String tenancyId) {
    rwLock.writeLock().lock();
    try {
      CaseInstance existing = store.get(instance.getUuid());
      if (existing != null && instance.getVersion() != existing.getVersion()) {
        throw new StaleVersionException(
            instance.getUuid(), instance.getVersion(), existing.getVersion());
      }
      if (recoveryStrategy != null && instance.getCaseContext() != null) {
        recoveryStrategy.onContextChanged(instance, instance.getCaseContext());
      }
      instance.setVersion(instance.getVersion() + 1);
      instance.tenancyId = tenancyId;
      store.put(instance.getUuid(), instance.deepCopy());
      eventLogRepository.append(eventLog, tenancyId);
    } finally {
      rwLock.writeLock().unlock();
    }
  }

  @Override
  public List<CaseInstance> findByStatus(CaseStatus status, String tenancyId) {
    rwLock.readLock().lock();
    try {
      return store.values().stream()
          .filter(ci -> tenancyId.equals(ci.tenancyId) && ci.getState() == status)
          .map(CaseInstance::deepCopy)
          .toList();
    } finally {
      rwLock.readLock().unlock();
    }
  }

  @Override
  public List<CaseInstance> findAll(String tenancyId) {
    rwLock.readLock().lock();
    try {
      return store.values().stream()
          .filter(ci -> tenancyId.equals(ci.tenancyId))
          .map(CaseInstance::deepCopy)
          .toList();
    } finally {
      rwLock.readLock().unlock();
    }
  }

  @Override
  public List<CaseInstance> findByNamespaceAndName(
      String namespace, String name, String tenancyId) {
    rwLock.readLock().lock();
    try {
      return store.values().stream()
          .filter(
              ci ->
                  tenancyId.equals(ci.tenancyId)
                      && ci.getCaseMetaModel() != null
                      && namespace.equals(ci.getCaseMetaModel().getNamespace())
                      && name.equals(ci.getCaseMetaModel().getName()))
          .map(CaseInstance::deepCopy)
          .toList();
    } finally {
      rwLock.readLock().unlock();
    }
  }

  @Override
  public List<CaseInstance> query(CaseInstanceQuery query, String tenancyId) {
    rwLock.readLock().lock();
    try {
      return store.values().stream()
          .filter(i -> i.tenancyId != null && i.tenancyId.equals(tenancyId))
          .filter(i -> query.status() == null || query.status().equals(i.getState()))
          .filter(
              i -> {
                if (query.namespace() == null) {
                  return true;
                }
                var meta = i.getCaseMetaModel();
                return meta != null && query.namespace().equals(meta.getNamespace());
              })
          .filter(
              i -> {
                if (query.name() == null) {
                  return true;
                }
                var meta = i.getCaseMetaModel();
                return meta != null && query.name().equals(meta.getName());
              })
          .filter(
              i -> {
                if (query.query() == null) {
                  return true;
                }
                var meta = i.getCaseMetaModel();
                if (meta == null) {
                  return false;
                }
                String q = query.query().toLowerCase();
                return (meta.getNamespace() != null
                        && meta.getNamespace().toLowerCase().contains(q))
                    || (meta.getName() != null && meta.getName().toLowerCase().contains(q));
              })
          .skip((long) query.page() * query.size())
          .limit(query.size())
          .map(CaseInstance::deepCopy)
          .toList();
    } finally {
      rwLock.readLock().unlock();
    }
  }

  @Override
  public long count(CaseInstanceQuery query, String tenancyId) {
    rwLock.readLock().lock();
    try {
      return store.values().stream()
          .filter(i -> i.tenancyId != null && i.tenancyId.equals(tenancyId))
          .filter(i -> query.status() == null || query.status().equals(i.getState()))
          .filter(
              i -> {
                if (query.namespace() == null) {
                  return true;
                }
                var meta = i.getCaseMetaModel();
                return meta != null && query.namespace().equals(meta.getNamespace());
              })
          .filter(
              i -> {
                if (query.name() == null) {
                  return true;
                }
                var meta = i.getCaseMetaModel();
                return meta != null && query.name().equals(meta.getName());
              })
          .filter(
              i -> {
                if (query.query() == null) {
                  return true;
                }
                var meta = i.getCaseMetaModel();
                if (meta == null) {
                  return false;
                }
                String q = query.query().toLowerCase();
                return (meta.getNamespace() != null
                        && meta.getNamespace().toLowerCase().contains(q))
                    || (meta.getName() != null && meta.getName().toLowerCase().contains(q));
              })
          .count();
    } finally {
      rwLock.readLock().unlock();
    }
  }

  @Override
  public java.util.List<CaseInstance> findNonTerminal(int batchSize) {
    rwLock.readLock().lock();
    try {
      return store.values().stream()
          .filter(ci -> ci.getState() != null && !ci.getState().isTerminal())
          .limit(batchSize)
          .toList();
    } finally {
      rwLock.readLock().unlock();
    }
  }

  @Override
  public void reset() {
    store.clear();
    idSeq.set(0);
  }
}
