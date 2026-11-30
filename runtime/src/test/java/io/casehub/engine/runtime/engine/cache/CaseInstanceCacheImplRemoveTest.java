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
package io.casehub.engine.runtime.engine.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.casehub.engine.common.internal.model.CaseInstance;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CaseInstanceCacheImplRemoveTest {

  @Test
  void remove_evicts_single_case() {
    var cache = new CaseInstanceCacheImpl();
    var instance = new CaseInstance();
    UUID caseId = UUID.randomUUID();
    instance.setUuid(caseId);
    cache.put(instance);

    assertNotNull(cache.get(caseId));

    cache.remove(caseId);

    assertNull(cache.get(caseId));
  }

  @Test
  void remove_leaves_other_cases() {
    var cache = new CaseInstanceCacheImpl();
    UUID caseA = UUID.randomUUID();
    UUID caseB = UUID.randomUUID();

    var instanceA = new CaseInstance();
    instanceA.setUuid(caseA);
    cache.put(instanceA);

    var instanceB = new CaseInstance();
    instanceB.setUuid(caseB);
    cache.put(instanceB);

    cache.remove(caseA);

    assertNull(cache.get(caseA));
    assertNotNull(cache.get(caseB));
    assertEquals(1, cache.getAll().size());
  }

  @Test
  void remove_nonexistent_is_noop() {
    var cache = new CaseInstanceCacheImpl();
    cache.remove(UUID.randomUUID());
    assertEquals(0, cache.getAll().size());
  }
}
