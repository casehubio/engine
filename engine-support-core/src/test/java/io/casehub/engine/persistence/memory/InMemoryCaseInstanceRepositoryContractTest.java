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
package io.casehub.engine.persistence.memory;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.api.model.CaseStatus;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.CaseInstanceRepositoryContractTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InMemoryCaseInstanceRepositoryContractTest extends CaseInstanceRepositoryContractTest {

  private final InMemoryCaseInstanceRepository repo =
      new InMemoryCaseInstanceRepository(new InMemoryEventLogRepository());

  @Override
  protected CaseInstanceRepository repository() {
    return repo;
  }

  @Override
  protected String tenancyId() {
    return "test-tenant";
  }

  @Test
  void findByUuid_returnsDetachedCopy() {
    CaseInstance saved = saveInstance();
    CaseInstance a = repo.findByUuid(saved.getUuid(), tenancyId()).orElseThrow();
    CaseInstance b = repo.findByUuid(saved.getUuid(), tenancyId()).orElseThrow();
    assertThat(a).isNotSameAs(b);
  }

  @Test
  void mutatingReturnedInstance_doesNotAffectStore() {
    CaseInstance saved = saveInstance();
    CaseInstance fetched = repo.findByUuid(saved.getUuid(), tenancyId()).orElseThrow();
    fetched.setActorId("mutated");
    CaseInstance fresh = repo.findByUuid(saved.getUuid(), tenancyId()).orElseThrow();
    assertThat(fresh.getActorId()).isNotEqualTo("mutated");
  }

  private CaseInstance saveInstance() {
    CaseInstance ci = new CaseInstance();
    ci.setUuid(UUID.randomUUID());
    ci.setState(CaseStatus.RUNNING);
    ci.setActorId("original-actor");
    return repo.save(ci, tenancyId());
  }
}
