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

import io.casehub.persistence.jpa.RlsPolicySetup;
import io.casehub.persistence.jpa.TenantContextManager;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * Replaces {@code PersistenceProducers} when running under H2 (which does not support PostgreSQL
 * RLS or {@code SET LOCAL}). The original producer is excluded via {@link JpaRestartTestProfile}.
 *
 * <p>An alternative without priority: only {@link JpaRestartTestProfile} enables it, so other
 * Quarkus tests in this module keep {@code PersistenceProducers} and see no ambiguity.
 */
@Alternative
@ApplicationScoped
public class H2PersistenceProducers {

  @Inject EntityManager em;

  @Produces
  @ApplicationScoped
  TenantContextManager noOpTenantContextManager() {
    return new TenantContextManager(em, false) {
      @Override
      public void setTenantContext(String tenancyId) {
        // no-op: H2 does not support SET LOCAL for RLS
      }

      @Override
      public void setCrossTenantContext() {
        // no-op
      }
    };
  }

  @Produces
  @ApplicationScoped
  RlsPolicySetup noOpRlsPolicySetup() {
    return new RlsPolicySetup(null, false);
  }
}
