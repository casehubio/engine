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
package io.casehub.work.engine.recovery;

import io.casehub.engine.common.internal.model.PlanItemRecord;
import io.casehub.engine.common.spi.CrossTenantPlanModelStore;
import io.casehub.work.api.WorkItemRef;
import io.casehub.work.api.spi.WorkItemCreator;
import io.casehub.work.engine.CompletionResult;
import io.casehub.work.engine.PlanItemCompletionApplier;
import io.casehub.work.engine.PlanItemRef;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Optional;
import org.jboss.logging.Logger;

@ApplicationScoped
public class HumanTaskRecoveryService
    implements io.casehub.engine.common.spi.StartupRecoveryParticipant {

  private static final Logger LOG = Logger.getLogger(HumanTaskRecoveryService.class);

  private final CrossTenantPlanModelStore planItemStore;
  private final WorkItemCreator           workItemCreator;
  private final PlanItemCompletionApplier applier;

  @Inject
  public HumanTaskRecoveryService(
      CrossTenantPlanModelStore planItemStore,
      WorkItemCreator workItemCreator,
      PlanItemCompletionApplier applier) {
    this.planItemStore = planItemStore;
    this.workItemCreator = workItemCreator;
    this.applier = applier;
  }

  @Override
  public int priority() {
    return 25;
  }

  @Override
  public void recover() {
    init();
  }

  @io.quarkus.scheduler.Scheduled(
      every = "${casehub.work.reconciliation.interval:PT5M}",
      concurrentExecution = io.quarkus.scheduler.Scheduled.ConcurrentExecution.SKIP)
  void reconcile() {
    init();
  }

  public void init() {
    List<PlanItemRecord> delegated = planItemStore.findAllDelegated();
    if (delegated.isEmpty()) {
      LOG.debug("HumanTaskRecoveryService: no DELEGATED PlanItems found — nothing to recover");
      return;
    }
    LOG.infof(
        "HumanTaskRecoveryService: scanning %d DELEGATED PlanItem(s) for offline completions",
        delegated.size());
    int recovered = 0;
    for (PlanItemRecord r : delegated) {
      if (tryRecover(r)) {
        recovered++;
      }
    }
    LOG.infof(
        "HumanTaskRecoveryService: %d PlanItem(s) recovered out of %d scanned",
        recovered, delegated.size());
  }

  private boolean tryRecover(PlanItemRecord r) {
    try {
      String callerRef = PlanItemRef.encode(r.caseId(), r.planItemId());
      Optional<WorkItemRef> refOpt = workItemCreator.findByCallerRef(callerRef);

      if (refOpt.isEmpty()) {
        LOG.debugf(
            "No WorkItem found for callerRef=%s — WorkItem may have been cleaned up; skipping",
            callerRef);
        return false;
      }

      WorkItemRef ref = refOpt.get();
      if (!ref.status().isTerminal()) {
        LOG.debugf(
            "WorkItem %s for callerRef=%s is still in-flight (status=%s) — skipping",
            ref.id(), callerRef, ref.status());
        return false;
      }

      CompletionResult result = applier.apply(r.caseId(), r.planItemId(), ref.status(), ref, null);
      if (result == CompletionResult.APPLIED) {
        LOG.infof(
            "Recovered PlanItem %s in case %s — WorkItem %s was %s",
            r.planItemId(), r.caseId(), ref.id(), ref.status());
        return true;
      }
      LOG.debugf("PlanItem %s recovery result: %s", r.planItemId(), result);
      return false;
    } catch (Exception e) {
      LOG.warnf(e, "Reconciliation failed for PlanItem %s case %s", r.planItemId(), r.caseId());
      return false;
    }
  }
}
