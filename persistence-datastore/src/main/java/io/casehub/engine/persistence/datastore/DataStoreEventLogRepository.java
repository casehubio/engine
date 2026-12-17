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
import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.api.model.event.EventStreamType;
import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.spi.CrossTenantEventLogRepository;
import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.common.spi.query.EventLogQuery;
import io.casehub.platform.api.data.DataCollection;
import io.casehub.platform.api.data.DataContext;
import io.casehub.platform.api.data.DataStore;
import io.casehub.platform.api.data.Filter;
import io.casehub.platform.api.data.FilterOp;
import io.casehub.platform.api.data.Query;
import io.casehub.platform.api.data.QueryResult;
import io.casehub.platform.api.data.SortDirection;
import io.casehub.platform.api.data.SortField;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

public class DataStoreEventLogRepository
    implements EventLogRepository, CrossTenantEventLogRepository {

  private static final DataContext SYSTEM_CTX = new DataContext("__engine__", "engine");

  private final DataCollection collection;
  private final AtomicLong idSeq;
  private final AtomicLong seqCounter;

  public DataStoreEventLogRepository(DataStore dataStore) {
    dataStore.register(EventLogSchema.descriptor());
    this.collection = dataStore.collection(EventLogSchema.COLLECTION);
    this.idSeq = new AtomicLong(initCounter("id"));
    this.seqCounter = new AtomicLong(initCounter("seq"));
  }

  private long initCounter(String field) {
    QueryResult result =
        collection.query(
            new Query(List.of(), List.of(new SortField(field, SortDirection.DESC)), 0, 1),
            SYSTEM_CTX);
    if (result.records().isEmpty()) return 0;
    ObjectNode top = result.records().get(0);
    return top.has(field) ? top.get(field).asLong(0) : 0;
  }

  @Override
  public void append(EventLog eventLog, String tenancyId) {
    eventLog.id = idSeq.incrementAndGet();
    eventLog.tenancyId = tenancyId;
    eventLog.setSeq(seqCounter.incrementAndGet());
    ObjectNode record = EventLogMapper.toRecord(eventLog);
    collection.insert(String.valueOf(eventLog.id), record, SYSTEM_CTX);
  }

  @Override
  public Long appendAndReturnId(EventLog eventLog, String tenancyId) {
    append(eventLog, tenancyId);
    return eventLog.id;
  }

  @Override
  public EventLog findById(Long id, String tenancyId) {
    Optional<ObjectNode> opt = collection.get(String.valueOf(id), SYSTEM_CTX);
    if (opt.isEmpty()) return null;
    EventLog log = EventLogMapper.fromRecord(opt.get());
    if (!tenancyId.equals(log.tenancyId)) return null;
    return log;
  }

  @Override
  public List<EventLog> findSchedulingEvents(
      UUID caseId, String workerId, Instant after, String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("caseId", FilterOp.EQ, caseId.toString()));
    filters.add(new Filter("workerId", FilterOp.EQ, workerId));
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    List<ObjectNode> records = queryAll(filters, List.of(new SortField("seq", SortDirection.ASC)));
    return records.stream()
        .map(EventLogMapper::fromRecord)
        .filter(
            e ->
                e.getEventType() == CaseHubEventType.WORKER_SCHEDULED
                    || e.getEventType() == CaseHubEventType.WORKER_EXECUTION_STARTED
                    || e.getEventType() == CaseHubEventType.WORKER_EXECUTION_COMPLETED)
        .filter(e -> after == null || e.getTimestamp().isAfter(after))
        .toList();
  }

  @Override
  public List<EventLog> findByCaseAndTypes(
      UUID caseId, Collection<CaseHubEventType> types, String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("caseId", FilterOp.EQ, caseId.toString()));
    filters.add(new Filter("eventType", FilterOp.IN, types.stream().map(Enum::name).toList()));
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    List<ObjectNode> records = queryAll(filters, List.of(new SortField("seq", SortDirection.ASC)));
    return records.stream().map(EventLogMapper::fromRecord).toList();
  }

  @Override
  public List<EventLog> findByCaseAndWorkerAndType(
      UUID caseId, String workerId, CaseHubEventType type, String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("caseId", FilterOp.EQ, caseId.toString()));
    filters.add(new Filter("workerId", FilterOp.EQ, workerId));
    filters.add(new Filter("eventType", FilterOp.EQ, type.name()));
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    List<ObjectNode> records = queryAll(filters, List.of());
    return records.stream().map(EventLogMapper::fromRecord).toList();
  }

  @Override
  public void deleteByCaseAndWorkerAndType(
      UUID caseId, String workerId, CaseHubEventType type, String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("caseId", FilterOp.EQ, caseId.toString()));
    filters.add(new Filter("workerId", FilterOp.EQ, workerId));
    filters.add(new Filter("eventType", FilterOp.EQ, type.name()));
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    List<ObjectNode> records = queryAll(filters, List.of());
    for (ObjectNode record : records) {
      long id = record.get("id").asLong();
      collection.delete(String.valueOf(id), SYSTEM_CTX);
    }
  }

  @Override
  public List<EventLog> findByWorkerAndType(
      String workerId, CaseHubEventType type, String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("workerId", FilterOp.EQ, workerId));
    filters.add(new Filter("eventType", FilterOp.EQ, type.name()));
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    List<ObjectNode> records = queryAll(filters, List.of());
    return records.stream().map(EventLogMapper::fromRecord).toList();
  }

  @Override
  public List<EventLog> findByCaseWithFilters(
      UUID caseId,
      Collection<CaseHubEventType> eventTypes,
      Collection<EventStreamType> streamTypes,
      String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("caseId", FilterOp.EQ, caseId.toString()));
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    if (eventTypes != null && !eventTypes.isEmpty()) {
      filters.add(
          new Filter("eventType", FilterOp.IN, eventTypes.stream().map(Enum::name).toList()));
    }
    if (streamTypes != null && !streamTypes.isEmpty()) {
      filters.add(
          new Filter("streamType", FilterOp.IN, streamTypes.stream().map(Enum::name).toList()));
    }
    List<ObjectNode> records = queryAll(filters, List.of(new SortField("seq", SortDirection.ASC)));
    return records.stream().map(EventLogMapper::fromRecord).toList();
  }

  @Override
  public List<EventLog> query(EventLogQuery query, String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("caseId", FilterOp.EQ, query.caseId().toString()));
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    if (query.eventTypes() != null && !query.eventTypes().isEmpty()) {
      filters.add(
          new Filter(
              "eventType", FilterOp.IN, query.eventTypes().stream().map(Enum::name).toList()));
    }
    if (query.streamTypes() != null && !query.streamTypes().isEmpty()) {
      filters.add(
          new Filter(
              "streamType", FilterOp.IN, query.streamTypes().stream().map(Enum::name).toList()));
    }
    QueryResult result =
        collection.query(
            new Query(
                filters,
                List.of(
                    new SortField("timestamp", SortDirection.ASC),
                    new SortField("seq", SortDirection.ASC)),
                query.page(),
                query.size()),
            SYSTEM_CTX);
    return result.records().stream().map(EventLogMapper::fromRecord).toList();
  }

  @Override
  public long count(EventLogQuery query, String tenancyId) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("caseId", FilterOp.EQ, query.caseId().toString()));
    filters.add(new Filter("tenancyId", FilterOp.EQ, tenancyId));
    if (query.eventTypes() != null && !query.eventTypes().isEmpty()) {
      filters.add(
          new Filter(
              "eventType", FilterOp.IN, query.eventTypes().stream().map(Enum::name).toList()));
    }
    if (query.streamTypes() != null && !query.streamTypes().isEmpty()) {
      filters.add(
          new Filter(
              "streamType", FilterOp.IN, query.streamTypes().stream().map(Enum::name).toList()));
    }
    return collection.count(new Query(filters, List.of(), 0, 1), SYSTEM_CTX);
  }

  // ── CrossTenantEventLogRepository methods ──────────────────────────────

  @Override
  public List<EventLog> findByTypes(Collection<CaseHubEventType> types) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("eventType", FilterOp.IN, types.stream().map(Enum::name).toList()));
    List<ObjectNode> records = queryAll(filters, List.of(new SortField("seq", SortDirection.ASC)));
    return records.stream().map(EventLogMapper::fromRecord).toList();
  }

  @Override
  public List<EventLog> findByCaseAndTypes(UUID caseId, Collection<CaseHubEventType> types) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("caseId", FilterOp.EQ, caseId.toString()));
    filters.add(new Filter("eventType", FilterOp.IN, types.stream().map(Enum::name).toList()));
    List<ObjectNode> records = queryAll(filters, List.of(new SortField("seq", SortDirection.ASC)));
    return records.stream().map(EventLogMapper::fromRecord).toList();
  }

  @Override
  public List<String> findSubmittedWorkWithoutCompletion() {
    Set<String> submitted =
        findByTypes(List.of(CaseHubEventType.WORK_SUBMITTED)).stream()
            .map(
                e ->
                    e.getMetadata() != null
                        ? e.getMetadata().path("correlationKey").asText(null)
                        : null)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());

    Set<String> completed =
        findByTypes(List.of(CaseHubEventType.WORK_COMPLETED)).stream()
            .map(
                e ->
                    e.getMetadata() != null
                        ? e.getMetadata().path("correlationKey").asText(null)
                        : null)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());

    submitted.removeAll(completed);
    return List.copyOf(submitted);
  }

  @Override
  public Optional<EventLog> findById(Long id) {
    return collection.get(String.valueOf(id), SYSTEM_CTX).map(EventLogMapper::fromRecord);
  }

  @Override
  public List<EventLog> findByCaseAndWorkerAndType(
      UUID caseId, String workerId, CaseHubEventType type) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("caseId", FilterOp.EQ, caseId.toString()));
    filters.add(new Filter("workerId", FilterOp.EQ, workerId));
    filters.add(new Filter("eventType", FilterOp.EQ, type.name()));
    List<ObjectNode> records = queryAll(filters, List.of());
    return records.stream().map(EventLogMapper::fromRecord).toList();
  }

  @Override
  public List<EventLog> findByWorkerAndTypeAcrossTenants(String workerId, CaseHubEventType type) {
    List<Filter> filters = new ArrayList<>();
    filters.add(new Filter("workerId", FilterOp.EQ, workerId));
    filters.add(new Filter("eventType", FilterOp.EQ, type.name()));
    List<ObjectNode> records = queryAll(filters, List.of());
    return records.stream().map(EventLogMapper::fromRecord).toList();
  }

  // ── Internal helpers ───────────────────────────────────────────────────

  private List<ObjectNode> queryAll(List<Filter> filters, List<SortField> sort) {
    int page = 0;
    int pageSize = 100;
    List<ObjectNode> all = new ArrayList<>();
    while (true) {
      QueryResult result = collection.query(new Query(filters, sort, page, pageSize), SYSTEM_CTX);
      all.addAll(result.records());
      if (result.records().size() < pageSize) break;
      page++;
    }
    return all;
  }
}
