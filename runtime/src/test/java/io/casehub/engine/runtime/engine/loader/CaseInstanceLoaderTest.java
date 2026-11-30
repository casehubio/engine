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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseNotFoundException;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CaseInstanceLoaderTest {

  @Test
  void load_returns_cached_instance() {
    var cache = mock(CaseInstanceCache.class);
    var repo = mock(CaseInstanceRepository.class);
    var loader = new CaseInstanceLoader(repo, cache);
    UUID caseId = UUID.randomUUID();
    var cached = new CaseInstance();
    cached.setUuid(caseId);
    when(cache.get(caseId)).thenReturn(cached);

    CaseInstance result = loader.load(caseId, "t");

    assertSame(cached, result);
    verify(repo, never()).findByUuid(any(), any());
  }

  @Test
  void load_fetches_from_db_on_cache_miss() {
    var cache = mock(CaseInstanceCache.class);
    var repo = mock(CaseInstanceRepository.class);
    var loader = new CaseInstanceLoader(repo, cache);
    UUID caseId = UUID.randomUUID();
    var dbInstance = new CaseInstance();
    dbInstance.setUuid(caseId);
    when(cache.get(caseId)).thenReturn(null);
    when(repo.findByUuid(caseId, "t")).thenReturn(Optional.of(dbInstance));

    CaseInstance result = loader.load(caseId, "t");

    assertNotNull(result);
    verify(cache).put(any());
  }

  @Test
  void load_returns_null_when_not_found() {
    var cache = mock(CaseInstanceCache.class);
    var repo = mock(CaseInstanceRepository.class);
    var loader = new CaseInstanceLoader(repo, cache);
    UUID caseId = UUID.randomUUID();
    when(cache.get(caseId)).thenReturn(null);
    when(repo.findByUuid(caseId, "t")).thenReturn(Optional.empty());

    CaseInstance result = loader.load(caseId, "t");

    assertNull(result);
  }

  @Test
  void require_throws_on_absent_case() {
    var cache = mock(CaseInstanceCache.class);
    var repo = mock(CaseInstanceRepository.class);
    var loader = new CaseInstanceLoader(repo, cache);
    UUID caseId = UUID.randomUUID();
    when(cache.get(caseId)).thenReturn(null);
    when(repo.findByUuid(caseId, "t")).thenReturn(Optional.empty());

    assertThrows(CaseNotFoundException.class, () -> loader.require(caseId, "t"));
  }

  @Test
  void evict_removes_from_cache() {
    var cache = mock(CaseInstanceCache.class);
    var repo = mock(CaseInstanceRepository.class);
    var loader = new CaseInstanceLoader(repo, cache);
    UUID caseId = UUID.randomUUID();

    loader.evict(caseId);

    verify(cache).remove(caseId);
  }
}
