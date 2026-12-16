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
package io.casehub.engine.runtime.restart;

import io.quarkus.test.junit.QuarkusTestProfile;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class JpaRestartTestProfile implements QuarkusTestProfile {

  @Override
  public String getConfigProfile() {
    return "restart";
  }

  @Override
  public Set<Class<?>> getEnabledAlternatives() {
    return Set.of(H2PersistenceProducers.class);
  }

  @Override
  public Map<String, String> getConfigOverrides() {
    var config = new HashMap<String, String>();
    config.put(
        "quarkus.arc.exclude-types",
        // Global excludes from application.properties (must be preserved)
        "io.casehub.work.core.strategy.RoundRobinStrategy,"
            + "io.casehub.ledger.service.CaseLedgerEventCapture,"
            + "io.casehub.ledger.service.WorkerDecisionEventCapture,"
            + "io.casehub.ledger.quarkus.LedgerBeans,"
            + "io.casehub.ledger.quarkus.WorkerDecisionEventCaptureAdapter,"
            + "io.casehub.ledger.quarkus.CaseLedgerEventCaptureAdapter,"
            + "io.casehub.ledger.quarkus.TrustRoutingPreferenceRegistrarAdapter,"
            + "io.casehub.engine.actorstate.ActorStateResource,"
            // JPA restart test: exclude testing alternatives so JPA repos win
            + "io.casehub.testing.TestCaseInstanceRepository,"
            + "io.casehub.testing.TestCaseMetaModelRepository,"
            + "io.casehub.testing.TestEventLogRepository,"
            + "io.casehub.testing.TestSubCaseGroupRepository,"
            // In-memory stores (e.g. plan model, @Priority 100) outrank JPA and are cleared on
            // restart
            + "io.casehub.engine.persistence.memory.quarkus.PersistenceMemoryBeans,"
            // Exclude PostgreSQL-specific producers; H2PersistenceProducers replaces them
            + "io.casehub.persistence.jpa.PersistenceProducers");
    return config;
  }
}
