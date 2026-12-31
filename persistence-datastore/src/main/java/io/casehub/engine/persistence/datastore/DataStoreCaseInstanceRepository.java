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
package io.casehub.engine.persistence.datastore;

import com.fasterxml.jackson.databind.node.ObjectNode;
import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.common.spi.query.CaseInstanceQuery;
import io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy;
import io.casehub.platform.api.data.DataCollection;
import io.casehub.platform.api.data.DataContext;
import io.casehub.platform.api.data.DataStore;
import io.casehub.platform.api.data.Filter;
import io.casehub.platform.api.data.FilterOp;
import io.casehub.platform.api.data.MergeStrategy;
import io.casehub.platform.api.data.Query;
import io.casehub.platform.api.data.QueryResult;
import io.casehub.platform.api.data.SortDirection;
import io.casehub.platform.api.data.SortField;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

public class DataStoreCaseInstanceRepository
    implements CaseInstanceRepository, CrossTenantCaseInstanceRepository {

  private static final DataContext SYSTEM_CTX = new DataContext("__engine__", "engine");
  private static final List<String> NON_TERMINAL_STATES =
      List.of(
          CaseStatus.STARTING.name(),
          CaseStatus.RUNNING.name(),
          CaseStatus.WAITING.name(),
          CaseStatus.SUSPENDED.name(),
          CaseStatus.COMPENSATING.name(),
          CaseStatus.COMPENSATION_FAULTED.name());

  private final DataCollection collection;
  private final EventLogRepository eventLogRepository;
  private final CaseContextRecoveryStrategy recoveryStrategy;
  private final AtomicLong idSeq;

  public DataStoreCaseInstanceRepository(
      DataStore dataStore,
      EventLogRepository eventLogRepository,
      CaseContextRecoveryStrategy recoveryStrategy) {
    dataStore.register(CaseInstanceSchema.descriptor());
    this.collection = dataStore.collection(CaseInstanceSchema.COLLECTION);
    this.eventLogRepository = eventLogRepository;
    this.recoveryStrategy = recoveryStrategy;
    this.idSeq = new AtomicLong(initMaxId() + 1);
  }

  private long initMaxId() {
    QueryResult result =
        collection.query(
            new Query(List.of(), List.of(new SortField("id", SortDirection.DESC)), 0, 1),
            SYSTEM_CTX);
    if (result.records().isEmpty()) return 0;
    ObjectNode top = result.records().get(0);
    return top.has("id") ? top.get("id").asLong(0) : 0;
  }

  @Override
  public CaseInstance save(CaseInstance instance, String tenancyId) {
    instance.id = idSeq.getAndIncrement();
    instance.tenancyId = tenancyId;
    if (recoveryStrategy != null && instance.getCaseContext() != null) {
      recoveryStrategy.onContextChanged(instance, instance.getCaseContext());
    }
    ObjectNode record = CaseInstanceMapper.toRecord(instance);
    collection.insert(instance.getUuid().toString(), record, SYSTEM_CTX);
    instance.setVersion(1);
    return instance;
  }

  @Override
  public CaseInstance update(CaseInstance instance, String tenancyId) {
    instance.tenancyId = tenancyId;
    ObjectNode record = CaseInstanceMapper.toRecord(instance);
    try {
      collection.update(
          instance.getUuid().toString(),
          record,
          OptionalInt.of((int) instance.getVersion()),
          MergeStrategy.REPLACE,
          SYSTEM_CTX);
    } catch (io.casehub.platform.api.data.VersionConflictException e) {
      throw new io.casehub.engine.common.spi.StaleVersionException(
          instance.getUuid(), instance.getVersion(), -1);
    }
    instance.setVersion(instance.getVersion() + 1);
    return instance;
  }

  @Override
  public void updateLabels(UUID caseId, String tenancyId, java.util.Set<String> labels) {
    Optional<ObjectNode> opt = collection.get(caseId.toString(), SYSTEM_CTX);
    if (opt.isEmpty()) {
      return;
    }
    ObjectNode record = opt.get();
    String storedTenant = record.has("tenancyId") ? record.get("tenancyId").asText() : null;
    if (!tenancyId.equals(storedTenant)) {
      return;
    }

    com.fasterxml.jackson.databind.node.ArrayNode labelsArray = record.putArray("labels");
    for (String label : labels) {
      labelsArray.add(label);
    }
    collection.update(
        caseId.toString(), record, OptionalInt.empty(), MergeStrategy.REPLACE, SYSTEM_CTX);
  }

  @Override
  public Optional<CaseInstance> findByUuid(UUID uuid, String tenancyId) {
    return collection
        .get(uuid.toString(), SYSTEM_CTX)
        .filter(
            node -> {
              String storedTenant = node.has("tenancyId") ? node.get("tenancyId").asText() : null;
              return tenancyId.equals(storedTenant);
            })
        .map(CaseInstanceMapper::fromRecord);
  }

  @Override
  public Optional<CaseInstance> findByUuid(UUID caseId) {
    return collection.get(caseId.toString(), SYSTEM_CTX).map(CaseInstanceMapper::fromRecord);
  }

  @Override
  public List<CaseInstance> findNonTerminal(int batchSize) {
    Query q =
        new Query(
            List.of(new Filter("state", FilterOp.IN, NON_TERMINAL_STATES)),
            List.of(),
            0,
            batchSize);
    return toInstances(collection.query(q, SYSTEM_CTX).records());
  }

  @Override
  public void updateStateAndAppendEvent(
      CaseInstance instance, EventLog eventLog, String tenancyId) {
    if (recoveryStrategy != null && instance.getCaseContext() != null) {
      recoveryStrategy.onContextChanged(instance, instance.getCaseContext());
    }
    update(instance, tenancyId);
    eventLogRepository.append(eventLog, tenancyId);
  }

  @Override
  public List<CaseInstance> findByStatus(CaseStatus status, String tenancyId) {
    Query q =
        new Query(
            List.of(
                new Filter("state", FilterOp.EQ, status.name()),
                new Filter("tenancyId", FilterOp.EQ, tenancyId)),
            List.of(),
            0,
            Integer.MAX_VALUE);
    return toInstances(collection.query(q, SYSTEM_CTX).records());
  }

  @Override
  public List<CaseInstance> findAll(String tenancyId) {
    Query q =
        new Query(
            List.of(new Filter("tenancyId", FilterOp.EQ, tenancyId)),
            List.of(),
            0,
            Integer.MAX_VALUE);
    return toInstances(collection.query(q, SYSTEM_CTX).records());
  }

  @Override
  public List<CaseInstance> findByNamespaceAndName(
      String namespace, String name, String tenancyId) {
    Query q =
        new Query(
            List.of(
                new Filter("namespace", FilterOp.EQ, namespace),
                new Filter("name", FilterOp.EQ, name),
                new Filter("tenancyId", FilterOp.EQ, tenancyId)),
            List.of(),
            0,
            Integer.MAX_VALUE);
    return toInstances(collection.query(q, SYSTEM_CTX).records());
  }

  @Override
  public List<CaseInstance> query(CaseInstanceQuery query, String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    if (query.namespace() != null) {
      filters.add(new Filter("namespace", FilterOp.EQ, query.namespace()));
    }
    if (query.name() != null) {
      filters.add(new Filter("name", FilterOp.EQ, query.name()));
    }
    if (query.status() != null) {
      filters.add(new Filter("state", FilterOp.EQ, query.status().name()));
    }

    Query q = new Query(filters, List.of(), query.page(), query.size());
    List<CaseInstance> results = toInstances(collection.query(q, SYSTEM_CTX).records());

    if (query.query() != null && !query.query().isEmpty()) {
      String lower = query.query().toLowerCase();
      results =
          results.stream()
              .filter(
                  ci -> {
                    String ns =
                        ci.getCaseMetaModel() != null ? ci.getCaseMetaModel().getNamespace() : "";
                    String nm =
                        ci.getCaseMetaModel() != null ? ci.getCaseMetaModel().getName() : "";
                    return (ns != null && ns.toLowerCase().contains(lower))
                        || (nm != null && nm.toLowerCase().contains(lower));
                  })
              .toList();
    }

    return results;
  }

  @Override
  public long count(CaseInstanceQuery query, String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    if (query.namespace() != null) {
      filters.add(new Filter("namespace", FilterOp.EQ, query.namespace()));
    }
    if (query.name() != null) {
      filters.add(new Filter("name", FilterOp.EQ, query.name()));
    }
    if (query.status() != null) {
      filters.add(new Filter("state", FilterOp.EQ, query.status().name()));
    }

    if (query.query() != null && !query.query().isEmpty()) {
      Query q = new Query(filters, List.of(), 0, Integer.MAX_VALUE);
      List<CaseInstance> results = toInstances(collection.query(q, SYSTEM_CTX).records());
      String lower = query.query().toLowerCase();
      return results.stream()
          .filter(
              ci -> {
                String ns =
                    ci.getCaseMetaModel() != null ? ci.getCaseMetaModel().getNamespace() : "";
                String nm = ci.getCaseMetaModel() != null ? ci.getCaseMetaModel().getName() : "";
                return (ns != null && ns.toLowerCase().contains(lower))
                    || (nm != null && nm.toLowerCase().contains(lower));
              })
          .count();
    }

    Query q = new Query(filters, List.of(), 0, 1);
    return collection.count(q, SYSTEM_CTX);
  }

  private List<CaseInstance> toInstances(List<ObjectNode> records) {
    return records.stream().map(CaseInstanceMapper::fromRecord).toList();
  }
}
