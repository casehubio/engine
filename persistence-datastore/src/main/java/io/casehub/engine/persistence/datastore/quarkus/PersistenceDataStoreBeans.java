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
package io.casehub.engine.persistence.datastore.quarkus;

import io.casehub.engine.common.spi.EventLogRepository;
import io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy;
import io.casehub.engine.persistence.datastore.DataStoreCaseInstanceRepository;
import io.casehub.engine.persistence.datastore.DataStoreEventLogRepository;
import io.casehub.platform.api.data.DataStore;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class PersistenceDataStoreBeans {

  @Produces
  @DefaultBean
  @jakarta.inject.Singleton
  DataStore inMemoryDataStore() {
    return new io.casehub.platform.api.data.memory.InMemoryDataStore();
  }

  @Produces
  @DefaultBean
  @ApplicationScoped
  DataStoreEventLogRepository dataStoreEventLogRepository(DataStore dataStore) {
    return new DataStoreEventLogRepository(dataStore);
  }

  @Produces
  @DefaultBean
  @ApplicationScoped
  DataStoreCaseInstanceRepository dataStoreCaseInstanceRepository(
      DataStore dataStore,
      EventLogRepository eventLogRepository,
      Instance<CaseContextRecoveryStrategy> recoveryStrategy) {
    return new DataStoreCaseInstanceRepository(
        dataStore,
        eventLogRepository,
        recoveryStrategy.isResolvable() ? recoveryStrategy.get() : null);
  }
}
