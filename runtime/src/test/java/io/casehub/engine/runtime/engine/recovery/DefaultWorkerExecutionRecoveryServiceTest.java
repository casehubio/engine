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
package io.casehub.engine.runtime.engine.recovery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.model.CaseInstance;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DefaultWorkerExecutionRecoveryServiceTest {

  private DefaultWorkerExecutionRecoveryService service;
  private io.casehub.engine.runtime.engine.loader.CaseInstanceLoader loader;

  @BeforeEach
  void setUp() {
    service = new DefaultWorkerExecutionRecoveryService();
    loader =
        org.mockito.Mockito.mock(io.casehub.engine.runtime.engine.loader.CaseInstanceLoader.class);
    service.caseInstanceLoader = loader;
  }

  @Test
  void loadOrRestoreCaseInstance_delegatesToLoader() {
    UUID caseId = UUID.randomUUID();
    CaseInstance instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setState(CaseStatus.RUNNING);
    org.mockito.Mockito.when(loader.require(caseId, null)).thenReturn(instance);

    CaseInstance result = service.loadOrRestoreCaseInstance(caseId);

    assertNotNull(result);
    assertEquals(caseId, result.getUuid());
    org.mockito.Mockito.verify(loader).require(caseId, null);
  }

  @Test
  void loadOrRestoreCaseInstance_throwsWhenNotFound() {
    UUID caseId = UUID.randomUUID();
    org.mockito.Mockito.when(loader.require(caseId, null))
        .thenThrow(new io.casehub.engine.common.internal.model.CaseNotFoundException(caseId));

    org.junit.jupiter.api.Assertions.assertThrows(
        io.casehub.engine.common.internal.model.CaseNotFoundException.class,
        () -> service.loadOrRestoreCaseInstance(caseId));
  }

  @Test
  void cachedInstanceReturnedWithoutRecovery() {
    UUID caseId = UUID.randomUUID();
    CaseInstance instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setCaseContext(new io.casehub.engine.runtime.context.CaseContextImpl());
    org.mockito.Mockito.when(loader.require(caseId, null)).thenReturn(instance);

    CaseInstance recovered = service.loadOrRestoreCaseInstance(caseId);

    assertNotNull(recovered);
    assertNotNull(recovered.getCaseContext());
  }
}
