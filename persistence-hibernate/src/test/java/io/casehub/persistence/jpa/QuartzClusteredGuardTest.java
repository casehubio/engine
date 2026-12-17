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

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;

class QuartzClusteredGuardTest {

  private static final List<String> warnings = new ArrayList<>();

  private static final Logger testLogger =
      new Logger("test") {
        @Override
        public boolean isEnabled(Level level) {
          return true;
        }

        @Override
        protected void doLog(
            Level level,
            String loggerClassName,
            Object message,
            Object[] parameters,
            Throwable thrown) {
          if (level == Level.WARN) {
            warnings.add(String.valueOf(message));
          }
        }

        @Override
        protected void doLogf(
            Level level,
            String loggerClassName,
            String format,
            Object[] parameters,
            Throwable thrown) {
          if (level == Level.WARN) {
            warnings.add(String.format(format, parameters));
          }
        }
      };

  @Test
  void warn_whenJdbcCmtAndNotClustered() {
    warnings.clear();
    QuartzClusteredGuard.checkQuartzConfig("jdbc-cmt", false, testLogger);
    assertThat(warnings).hasSize(1);
    assertThat(warnings.get(0)).contains("clustering is disabled");
  }

  @Test
  void noWarn_whenJdbcCmtAndClustered() {
    warnings.clear();
    QuartzClusteredGuard.checkQuartzConfig("jdbc-cmt", true, testLogger);
    assertThat(warnings).isEmpty();
  }

  @Test
  void noWarn_whenNotJdbcCmt() {
    warnings.clear();
    QuartzClusteredGuard.checkQuartzConfig("ram", false, testLogger);
    assertThat(warnings).isEmpty();
  }
}
