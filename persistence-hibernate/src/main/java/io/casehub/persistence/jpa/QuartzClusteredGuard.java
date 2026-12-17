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

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class QuartzClusteredGuard {

  private static final Logger LOG = Logger.getLogger(QuartzClusteredGuard.class);

  @ConfigProperty(name = "quarkus.quartz.store-type", defaultValue = "ram")
  String storeType;

  @ConfigProperty(name = "quarkus.quartz.clustered", defaultValue = "false")
  boolean clustered;

  void onStart(@Observes StartupEvent event) {
    checkQuartzConfig(storeType, clustered, LOG);
  }

  static void checkQuartzConfig(String storeType, boolean clustered, Logger log) {
    if ("jdbc-cmt".equals(storeType) && !clustered) {
      log.warn(
          "Quartz is configured with JDBC store but clustering is disabled — "
              + "multiple nodes sharing the same database will double-fire scheduled tasks. "
              + "Set quarkus.quartz.clustered=true for multi-node deployments.");
    }
  }
}
