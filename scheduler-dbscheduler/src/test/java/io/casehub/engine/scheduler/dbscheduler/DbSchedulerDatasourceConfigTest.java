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
package io.casehub.engine.scheduler.dbscheduler;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DbSchedulerDatasourceConfigTest {

  @Test
  void configProperty_exists() {
    assertThat(DbSchedulerLifecycle.class.getDeclaredFields())
        .anyMatch(
            f -> {
              var ann =
                  f.getAnnotation(org.eclipse.microprofile.config.inject.ConfigProperty.class);
              return ann != null
                  && ann.name().equals("casehub.scheduler.dbscheduler.datasource-name");
            });
  }

  @Test
  void h2FallbackDataSource_isInMemory() throws Exception {
    var method = DbSchedulerLifecycle.class.getDeclaredMethod("createDataSource");
    method.setAccessible(true);
    javax.sql.DataSource ds = (javax.sql.DataSource) method.invoke(null);
    assertThat(ds).isNotNull();
    try (var conn = ds.getConnection()) {
      assertThat(conn.getMetaData().getURL()).contains("h2:mem");
    }
  }
}
