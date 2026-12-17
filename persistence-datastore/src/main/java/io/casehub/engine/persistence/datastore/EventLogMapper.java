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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.casehub.api.model.event.CaseHubEventType;
import io.casehub.api.model.event.EventStreamType;
import io.casehub.engine.common.internal.history.EventLog;
import java.time.Instant;
import java.util.UUID;

public final class EventLogMapper {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private EventLogMapper() {}

  public static ObjectNode toRecord(EventLog eventLog) {
    ObjectNode node = MAPPER.createObjectNode();
    node.put("id", eventLog.id);
    if (eventLog.getSeq() != null) node.put("seq", eventLog.getSeq());
    node.put("caseId", eventLog.getCaseId().toString());
    node.put("eventType", eventLog.getEventType().name());
    if (eventLog.getStreamType() != null) node.put("streamType", eventLog.getStreamType().name());
    if (eventLog.getWorkerId() != null) node.put("workerId", eventLog.getWorkerId());
    if (eventLog.getTimestamp() != null) node.put("timestamp", eventLog.getTimestamp().toString());
    if (eventLog.getPayload() != null) node.set("payload", eventLog.getPayload());
    if (eventLog.getMetadata() != null) node.set("metadata", eventLog.getMetadata());
    if (eventLog.tenancyId != null) node.put("tenancyId", eventLog.tenancyId);
    return node;
  }

  public static EventLog fromRecord(ObjectNode node) {
    EventLog eventLog = new EventLog();
    eventLog.id = node.get("id").asLong();
    if (node.has("seq")) eventLog.setSeq(node.get("seq").asLong());
    eventLog.setCaseId(UUID.fromString(node.get("caseId").asText()));
    eventLog.setEventType(CaseHubEventType.valueOf(node.get("eventType").asText()));
    if (node.has("streamType") && !node.get("streamType").isNull()) {
      eventLog.setStreamType(EventStreamType.valueOf(node.get("streamType").asText()));
    }
    if (node.has("workerId") && !node.get("workerId").isNull()) {
      eventLog.setWorkerId(node.get("workerId").asText());
    }
    if (node.has("timestamp") && !node.get("timestamp").isNull()) {
      eventLog.setTimestamp(Instant.parse(node.get("timestamp").asText()));
    }
    if (node.has("payload") && !node.get("payload").isNull()) {
      eventLog.setPayload(node.get("payload"));
    }
    if (node.has("metadata") && !node.get("metadata").isNull()) {
      eventLog.setMetadata(node.get("metadata"));
    }
    if (node.has("tenancyId") && !node.get("tenancyId").isNull()) {
      eventLog.tenancyId = node.get("tenancyId").asText();
    }
    return eventLog;
  }
}
