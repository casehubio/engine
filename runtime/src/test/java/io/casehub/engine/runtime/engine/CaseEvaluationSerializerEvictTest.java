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
package io.casehub.engine.runtime.engine;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import io.casehub.engine.runtime.engine.loader.CaseInstanceLoader;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CaseEvaluationSerializerEvictTest {

  @Test
  void evict_with_no_gate_does_not_evict_from_loader() {
    QuiescenceTracker qt = mock(QuiescenceTracker.class);
    CaseInstanceLoader loader = mock(CaseInstanceLoader.class);
    CaseEvaluationSerializer serializer =
        new CaseEvaluationSerializer(qt, null, loader, null, null, null, null);

    UUID caseId = UUID.randomUUID();
    serializer.evict(caseId);

    verifyNoInteractions(loader);
  }
}
