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
package io.casehub.persistence.jpa;

import io.casehub.engine.common.internal.model.PlanModelStateRecord;
import io.casehub.engine.common.internal.model.PlanModelStateSaveRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "plan_model_state")
public class PlanModelStateEntity {

  @Id
  @Column(name = "case_id")
  public UUID caseId;

  @Column(name = "focus", length = 500)
  public String focus;

  @Column(name = "focus_rationale", length = 1000)
  public String focusRationale;

  @Column(name = "resource_budget", columnDefinition = "text")
  public String resourceBudget;

  @Column(name = "requires_threshold_triggered", columnDefinition = "text")
  public String requiresThresholdTriggered;

  @Column(name = "configured", nullable = false)
  public boolean configured;

  @Column(name = "tenancy_id", nullable = false, length = 64)
  public String tenancyId;

  public PlanModelStateRecord toRecord() {
    return new PlanModelStateRecord(
        caseId,
        focus,
        focusRationale,
        resourceBudget,
        requiresThresholdTriggered,
        configured,
        tenancyId);
  }

  public static PlanModelStateEntity fromRequest(PlanModelStateSaveRequest r) {
    var e = new PlanModelStateEntity();
    e.caseId = r.caseId();
    e.focus = r.focus();
    e.focusRationale = r.focusRationale();
    e.resourceBudget = r.resourceBudget();
    e.requiresThresholdTriggered = r.requiresThresholdTriggered();
    e.configured = r.configured();
    e.tenancyId = r.tenancyId();
    return e;
  }
}
