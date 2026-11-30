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
package io.casehub.engine.runtime.engine.loader;

import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseNotFoundException;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import java.util.UUID;

public class CaseInstanceLoader {
  private final CaseInstanceRepository repository;
  private final CaseInstanceCache cache;

  public CaseInstanceLoader(CaseInstanceRepository repository, CaseInstanceCache cache) {
    this.repository = repository;
    this.cache = cache;
  }

  public CaseInstance load(UUID caseId, String tenancyId) {
    CaseInstance cached = cache.get(caseId);
    if (cached != null) return cached;
    CaseInstance instance = repository.findByUuid(caseId, tenancyId).orElse(null);
    if (instance == null) return null;
    rehydrate(instance);
    cache.put(instance);
    return instance;
  }

  public CaseInstance require(UUID caseId, String tenancyId) {
    CaseInstance instance = load(caseId, tenancyId);
    if (instance == null) throw new CaseNotFoundException(caseId);
    return instance;
  }

  public void evict(UUID caseId) {
    cache.remove(caseId);
  }

  private void rehydrate(CaseInstance instance) {
    // Phase 1: raw JSON fields stored by CaseInstanceMapper are deserialized here.
    // contextSnapshot → CaseContext deserialization is deferred to the engine layer
    // since it requires CaseDefinition for context schema resolution.
    // propagationContext JSON → PropagationContext deserialization will be added
    // when PropagationContext persistence is fully wired (child budget derivation).
  }
}
