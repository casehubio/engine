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
package io.casehub.testing;

import io.casehub.engine.common.internal.history.EventLog;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.recovery.CaseContextRecoveryStrategy;
import io.casehub.engine.persistence.memory.InMemoryCaseInstanceRepository;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

/** Auto-selected in-memory {@link CaseInstanceRepository} for {@code @QuarkusTest}. */
@Alternative
@Priority(1)
@ApplicationScoped
public class TestCaseInstanceRepository extends InMemoryCaseInstanceRepository {

  @Inject FailureInjector failureInjector;

  protected TestCaseInstanceRepository() {
    super(null);
  }

  @Inject
  public TestCaseInstanceRepository(
      io.casehub.engine.common.spi.EventLogRepository eventLogRepository,
      Instance<CaseContextRecoveryStrategy> recoveryStrategy) {
    super(eventLogRepository);
    if (recoveryStrategy.isResolvable()) {
      setRecoveryStrategy(recoveryStrategy.get());
    }
  }

  @Override
  public CaseInstance save(CaseInstance instance, String tenancyId) {
    failureInjector.checkOrThrow(FailurePoints.CASE_REPO_SAVE);
    return super.save(instance, tenancyId);
  }

  @Override
  public CaseInstance update(CaseInstance instance, String tenancyId) {
    failureInjector.checkOrThrow(FailurePoints.CASE_REPO_UPDATE);
    return super.update(instance, tenancyId);
  }

  @Override
  public void updateStateAndAppendEvent(
      CaseInstance instance, EventLog eventLog, String tenancyId) {
    failureInjector.checkOrThrow(FailurePoints.CASE_REPO_UPDATE_STATE);
    super.updateStateAndAppendEvent(instance, eventLog, tenancyId);
  }
}
