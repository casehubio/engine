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
package io.casehub.engine.rest;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import io.casehub.api.engine.CaseHub;
import io.casehub.api.engine.CaseHubRuntime;
import io.casehub.api.model.Binding;
import io.casehub.api.model.CaseDefinition;
import io.casehub.api.model.CaseStatus;
import io.casehub.api.model.ContextChangeTrigger;
import io.casehub.engine.common.spi.cache.CaseInstanceCache;
import io.casehub.worker.api.Capability;
import io.casehub.worker.api.Worker;
import io.casehub.worker.api.WorkerFunction;
import io.casehub.worker.api.WorkerResult;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * REST test against the real {@code CaseHubRuntimeImpl}. Proves that REST endpoints are wired to
 * the actual engine, not the test double. The context and overview endpoints hit {@code
 * runtime.query(caseId, ".")} which crashes with {@code ArrayIndexOutOfBoundsException} — this is
 * SURF-F3 (Phase 6 fix). Refs casehubio/engine#1376.
 */
@QuarkusTest
@TestProfile(RealRuntimeTestProfile.class)
class RealRuntimeRestTest {

  @Inject CaseHubRuntime runtime;
  @Inject CaseInstanceCache caseInstanceCache;
  @Inject RealRuntimeCaseHubBean caseHubBean;

  @Test
  void get_case_by_id_returns_instance_via_real_runtime() {
    UUID caseId = caseHubBean.startCase(Map.of("documentId", "doc-rest-1", "status", "processing"));

    await().atMost(10, TimeUnit.SECONDS).until(() -> caseInstanceCache.get(caseId) != null);

    given()
        .when()
        .get("/api/engine/cases/get-case-by-id/" + caseId)
        .then()
        .statusCode(200)
        .body("caseId", equalTo(caseId.toString()))
        .body("namespace", equalTo("test"))
        .body("name", equalTo("REST Real Runtime Test Case"));
  }

  @Test
  void get_plan_items_returns_list_via_real_runtime() {
    UUID caseId = caseHubBean.startCase(Map.of("documentId", "doc-rest-2", "status", "processing"));

    await().atMost(10, TimeUnit.SECONDS).until(() -> caseInstanceCache.get(caseId) != null);

    given().when().get("/api/engine/cases/get-plan-items/" + caseId).then().statusCode(200);
  }

  @Test
  void start_case_via_rest_uses_real_runtime() {
    given()
        .contentType("application/json")
        .body(
            Map.of(
                "namespace", "test",
                "name", "REST Real Runtime Test Case",
                "version", "1.0.0",
                "context", Map.of("documentId", "doc-rest-3", "status", "initial")))
        .when()
        .post("/api/engine/cases/start-case")
        .then()
        .statusCode(201)
        .body("caseId", notNullValue())
        .body("status", equalTo(CaseStatus.RUNNING.name()));
  }

  @Test
  void context_query_hits_real_runtime_not_test_double() {
    UUID caseId = caseHubBean.startCase(Map.of("documentId", "doc-rest-4", "status", "processing"));

    await().atMost(10, TimeUnit.SECONDS).until(() -> caseInstanceCache.get(caseId) != null);

    // getCaseContext calls runtime.query(caseId, ".") — the real runtime's
    // WritableLayerImpl.getPathInternal does not handle the root path, producing 500.
    // TestCaseHubRuntime.query ignores the path and returns the full context (always 200).
    // A 500 here proves we're hitting the real runtime (SURF-F3, Phase 6 fix).
    given().when().get("/api/engine/cases/get-case-context/" + caseId).then().statusCode(500);
  }

  @ApplicationScoped
  public static class RealRuntimeCaseHubBean extends CaseHub {

    @Override
    public CaseDefinition getDefinition() {
      Capability capability =
          Capability.builder()
              .name("processDocument")
              .inputSchema("{ documentId: .documentId }")
              .outputSchema("{ result: . }")
              .build();

      Worker worker =
          Worker.builder()
              .name("doc-processor")
              .capabilityName("processDocument")
              .function(
                  new WorkerFunction.Sync<>(
                      Map.class,
                      Map.class,
                      (input, scope) ->
                          WorkerResult.of(
                              Map.of("processed", true, "docId", input.get("documentId")))))
              .build();

      return CaseDefinition.builder()
          .namespace("test")
          .name("REST Real Runtime Test Case")
          .version("1.0.0")
          .capabilities(capability)
          .workers(worker)
          .bindings(
              Binding.builder()
                  .name("process-on-status")
                  .capability(capability)
                  .on(new ContextChangeTrigger(".status == \"processing\""))
                  .build())
          .build();
    }
  }
}
