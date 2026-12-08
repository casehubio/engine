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
package io.casehub.engine.rest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.casehub.api.acl.EngineResourceTypes;
import io.casehub.api.engine.EntityNotFoundException;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.view.CasePage;
import io.casehub.api.view.StartCaseRequest;
import io.casehub.engine.common.internal.model.CaseInstance;
import io.casehub.engine.common.internal.model.CaseMetaModel;
import io.casehub.engine.common.spi.CaseInstanceRepository;
import io.casehub.engine.common.spi.query.CaseInstanceQuery;
import io.casehub.platform.api.acl.AccessControlProvider;
import io.casehub.platform.api.acl.AccessDeniedException;
import io.casehub.platform.api.acl.AclAction;
import io.casehub.platform.api.acl.ResourceId;
import io.casehub.platform.api.identity.CurrentPrincipal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CaseServiceAclTest {

  private CaseService caseService;
  private UUID caseId;
  private CaseInstance instance;
  private boolean aclAllowed;
  private CaseInstanceRepository repository;
  private CurrentPrincipal principal;

  @BeforeEach
  void setUp() {
    caseId = UUID.randomUUID();
    instance = new CaseInstance();
    instance.setUuid(caseId);
    instance.setState(CaseStatus.RUNNING);
    aclAllowed = true;

    repository =
        new CaseInstanceRepository() {
          @Override
          public CaseInstance save(CaseInstance i, String t) {
            return i;
          }

          @Override
          public CaseInstance update(CaseInstance i, String t) {
            return i;
          }

          @Override
          public java.util.Optional<CaseInstance> findByUuid(UUID uuid, String tenancyId) {
            return uuid.equals(caseId) && "t1".equals(tenancyId)
                ? java.util.Optional.of(instance)
                : java.util.Optional.empty();
          }

          @Override
          public void updateStateAndAppendEvent(
              CaseInstance i, io.casehub.engine.common.internal.history.EventLog e, String t) {}
        };
    AccessControlProvider aclProvider =
        new AccessControlProvider() {
          @Override
          public boolean canAccess(String actorId, ResourceId resourceId, AclAction action) {
            return aclAllowed;
          }
        };
    principal =
        new CurrentPrincipal() {
          @Override
          public String actorId() {
            return "alice";
          }

          @Override
          public Set<String> groups() {
            return Set.of();
          }

          @Override
          public String tenancyId() {
            return "t1";
          }

          @Override
          public boolean isCrossTenantAdmin() {
            return false;
          }
        };
    caseService =
        new CaseService(aclProvider, principal, null, null, repository, null, null, null, null);
  }

  @Test
  void requireCaseAccess_allowed_returnsInstance() {
    CaseInstance result = caseService.requireCaseAccess(caseId, AclAction.READ);
    assertThat(result).isSameAs(instance);
  }

  @Test
  void requireCaseAccess_denied_throwsAccessDenied() {
    aclAllowed = false;
    assertThatThrownBy(() -> caseService.requireCaseAccess(caseId, AclAction.WRITE))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void requireCaseAccess_notFound_throwsEntityNotFound() {
    UUID unknownId = UUID.randomUUID();
    assertThatThrownBy(() -> caseService.requireCaseAccess(unknownId, AclAction.READ))
        .isInstanceOf(EntityNotFoundException.class);
  }

  @Test
  void requireCaseAccess_checksCorrectResourceId() {
    final ResourceId[] capturedResourceId = {null};
    AccessControlProvider capturingProvider =
        new AccessControlProvider() {
          @Override
          public boolean canAccess(String actorId, ResourceId resourceId, AclAction action) {
            capturedResourceId[0] = resourceId;
            return true;
          }
        };

    CaseService serviceWithCapture =
        new CaseService(
            capturingProvider, principal, null, null, repository, null, null, null, null);
    serviceWithCapture.requireCaseAccess(caseId, AclAction.ADMIN);
    assertThat(capturedResourceId[0])
        .isEqualTo(new ResourceId(EngineResourceTypes.CASE, caseId.toString()));
  }

  @Test
  void startCaseAndMap_denied_throwsAccessDenied() {
    aclAllowed = false;
    var request = new StartCaseRequest("ns", "name", "1.0", null);
    assertThatThrownBy(() -> caseService.startCaseAndMap(request, "t1"))
        .isInstanceOf(AccessDeniedException.class);
  }

  private CaseInstance makeCaseInstance(UUID id) {
    CaseInstance ci = new CaseInstance();
    ci.setUuid(id);
    ci.setState(CaseStatus.RUNNING);
    CaseMetaModel meta = new CaseMetaModel();
    meta.setNamespace("ns");
    meta.setName("test");
    meta.setVersion("1.0");
    ci.setCaseMetaModel(meta);
    return ci;
  }

  @Test
  void listCases_hasMore_correctAfterAclFiltering() {
    List<CaseInstance> allCases = new ArrayList<>();
    Set<UUID> deniedIds = new java.util.HashSet<>();
    for (int i = 0; i < 10; i++) {
      CaseInstance ci = makeCaseInstance(UUID.randomUUID());
      allCases.add(ci);
      if (i % 2 == 1) {
        deniedIds.add(ci.getUuid());
      }
    }

    CaseInstanceRepository paginatingRepo =
        new CaseInstanceRepository() {
          @Override
          public CaseInstance save(CaseInstance i, String t) {
            return i;
          }

          @Override
          public CaseInstance update(CaseInstance i, String t) {
            return i;
          }

          @Override
          public java.util.Optional<CaseInstance> findByUuid(UUID uuid, String tenancyId) {
            return java.util.Optional.empty();
          }

          @Override
          public void updateStateAndAppendEvent(
              CaseInstance i, io.casehub.engine.common.internal.history.EventLog e, String t) {}

          @Override
          public List<CaseInstance> query(CaseInstanceQuery query, String tenancyId) {
            int offset = query.page() * query.size();
            int end = Math.min(offset + query.size(), allCases.size());
            if (offset >= allCases.size()) {
              return List.of();
            }
            return allCases.subList(offset, end);
          }
        };

    AccessControlProvider selectiveAcl =
        new AccessControlProvider() {
          @Override
          public boolean canAccess(String actorId, ResourceId resourceId, AclAction action) {
            UUID resourceUuid = UUID.fromString(resourceId.id());
            return !deniedIds.contains(resourceUuid);
          }
        };

    CaseService svc =
        new CaseService(
            selectiveAcl, principal, null, null, paginatingRepo, null, null, null, null);

    CasePage page = svc.listCases(null, null, null, "t1", 0, 3, null);

    assertThat(page.items()).hasSizeLessThanOrEqualTo(3);
    assertThat(page.hasMore())
        .as("hasMore should be true: DB has more ACL-visible rows beyond this page")
        .isTrue();
  }

  @Test
  void listCases_hasMore_falseWhenDatabaseExhausted() {
    List<CaseInstance> allCases = new ArrayList<>();
    Set<UUID> deniedIds = new java.util.HashSet<>();
    for (int i = 0; i < 4; i++) {
      CaseInstance ci = makeCaseInstance(UUID.randomUUID());
      allCases.add(ci);
      if (i == 1) {
        deniedIds.add(ci.getUuid());
      }
    }

    CaseInstanceRepository paginatingRepo =
        new CaseInstanceRepository() {
          @Override
          public CaseInstance save(CaseInstance i, String t) {
            return i;
          }

          @Override
          public CaseInstance update(CaseInstance i, String t) {
            return i;
          }

          @Override
          public java.util.Optional<CaseInstance> findByUuid(UUID uuid, String tenancyId) {
            return java.util.Optional.empty();
          }

          @Override
          public void updateStateAndAppendEvent(
              CaseInstance i, io.casehub.engine.common.internal.history.EventLog e, String t) {}

          @Override
          public List<CaseInstance> query(CaseInstanceQuery query, String tenancyId) {
            int offset = query.page() * query.size();
            int end = Math.min(offset + query.size(), allCases.size());
            if (offset >= allCases.size()) {
              return List.of();
            }
            return allCases.subList(offset, end);
          }
        };

    AccessControlProvider selectiveAcl =
        new AccessControlProvider() {
          @Override
          public boolean canAccess(String actorId, ResourceId resourceId, AclAction action) {
            UUID resourceUuid = UUID.fromString(resourceId.id());
            return !deniedIds.contains(resourceUuid);
          }
        };

    CaseService svc =
        new CaseService(
            selectiveAcl, principal, null, null, paginatingRepo, null, null, null, null);

    CasePage page = svc.listCases(null, null, null, "t1", 0, 5, null);

    assertThat(page.items()).hasSize(3);
    assertThat(page.hasMore())
        .as("hasMore should be false: DB is exhausted, only 3 visible items total")
        .isFalse();
  }

  @Test
  void listCases_hasMore_conservativelyTrueWhenUncertain() {
    List<CaseInstance> allCases = new ArrayList<>();
    Set<UUID> deniedIds = new java.util.HashSet<>();
    for (int i = 0; i < 20; i++) {
      CaseInstance ci = makeCaseInstance(UUID.randomUUID());
      allCases.add(ci);
      if (i < 6) {
        deniedIds.add(ci.getUuid());
      }
    }

    CaseInstanceRepository paginatingRepo =
        new CaseInstanceRepository() {
          @Override
          public CaseInstance save(CaseInstance i, String t) {
            return i;
          }

          @Override
          public CaseInstance update(CaseInstance i, String t) {
            return i;
          }

          @Override
          public java.util.Optional<CaseInstance> findByUuid(UUID uuid, String tenancyId) {
            return java.util.Optional.empty();
          }

          @Override
          public void updateStateAndAppendEvent(
              CaseInstance i, io.casehub.engine.common.internal.history.EventLog e, String t) {}

          @Override
          public List<CaseInstance> query(CaseInstanceQuery query, String tenancyId) {
            int offset = query.page() * query.size();
            int end = Math.min(offset + query.size(), allCases.size());
            if (offset >= allCases.size()) {
              return List.of();
            }
            return allCases.subList(offset, end);
          }
        };

    AccessControlProvider selectiveAcl =
        new AccessControlProvider() {
          @Override
          public boolean canAccess(String actorId, ResourceId resourceId, AclAction action) {
            UUID resourceUuid = UUID.fromString(resourceId.id());
            return !deniedIds.contains(resourceUuid);
          }
        };

    CaseService svc =
        new CaseService(
            selectiveAcl, principal, null, null, paginatingRepo, null, null, null, null);

    CasePage page = svc.listCases(null, null, null, "t1", 0, 5, null);

    assertThat(page.items()).hasSizeLessThanOrEqualTo(5);
    assertThat(page.hasMore())
        .as("hasMore should be true: DB has more rows even though few passed ACL in this batch")
        .isTrue();
  }
}
