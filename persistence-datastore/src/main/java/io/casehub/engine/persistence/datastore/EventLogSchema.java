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

import io.casehub.platform.api.data.CollectionDescriptor;
import io.casehub.platform.api.data.FieldDescriptor;
import io.casehub.platform.api.data.FieldType;
import io.casehub.platform.api.data.IndexDescriptor;
import io.casehub.platform.api.data.IndexType;
import io.casehub.platform.api.data.StorageHint;
import java.util.List;

public final class EventLogSchema {

  public static final String COLLECTION = "event_logs";

  private EventLogSchema() {}

  public static CollectionDescriptor descriptor() {
    return new CollectionDescriptor(
        COLLECTION,
        List.of(
            new FieldDescriptor("id", FieldType.LONG, true, null),
            new FieldDescriptor("seq", FieldType.LONG, true, null),
            new FieldDescriptor("caseId", FieldType.STRING, true, null),
            new FieldDescriptor("eventType", FieldType.STRING, true, null),
            new FieldDescriptor("streamType", FieldType.STRING, false, null),
            new FieldDescriptor("workerId", FieldType.STRING, false, null),
            new FieldDescriptor("timestamp", FieldType.TIMESTAMP, true, null),
            new FieldDescriptor("tenancyId", FieldType.STRING, true, null)),
        List.of(
            new IndexDescriptor("idx_el_id", List.of("id"), IndexType.STANDARD),
            new IndexDescriptor("idx_el_seq", List.of("seq"), IndexType.STANDARD),
            new IndexDescriptor("idx_el_case_id", List.of("caseId"), IndexType.STANDARD),
            new IndexDescriptor("idx_el_worker_id", List.of("workerId"), IndexType.STANDARD),
            new IndexDescriptor("idx_el_tenancy", List.of("tenancyId"), IndexType.STANDARD)),
        List.of(),
        StorageHint.HYBRID);
  }
}
