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

import io.casehub.engine.common.spi.recovery.WorkerExecutionRecoveryService;
import io.casehub.platform.api.acl.WorkerCredentialStore;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.time.Duration;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class WorkerRecoveryCoordinator
    implements io.casehub.engine.common.spi.StartupRecoveryParticipant {

  private static final Logger LOG = Logger.getLogger(WorkerRecoveryCoordinator.class);

  private final WorkerExecutionRecoveryService recoveryService;
  private final java.util.Optional<WorkerCredentialStore> credentialStore;
  private final Duration recoveryTimeout;
  private volatile RecoveryStatus status = RecoveryStatus.PENDING;

  @Inject
  public WorkerRecoveryCoordinator(
      WorkerExecutionRecoveryService recoveryService,
      Instance<WorkerCredentialStore> credentialStore,
      @ConfigProperty(name = "casehub.engine.recovery.timeout", defaultValue = "60s")
          Duration recoveryTimeout) {
    this.recoveryService = recoveryService;
    this.credentialStore =
        credentialStore.isResolvable()
            ? java.util.Optional.of(credentialStore.get())
            : java.util.Optional.empty();
    this.recoveryTimeout = recoveryTimeout;
  }

  void onStart(@Observes @Priority(22) StartupEvent ev) {
    triggerRecovery();
  }

  void triggerRecovery() {
    var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
    try {
      var future = executor.submit(() -> recoveryService.recoverPendingScheduledWorkers());
      future.get(recoveryTimeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
      status = RecoveryStatus.COMPLETED;
      LOG.info("Worker execution recovery completed");
    } catch (java.util.concurrent.TimeoutException t) {
      status = RecoveryStatus.TIMED_OUT;
      LOG.errorf(
          "Worker execution recovery timed out after %s — proceeding with startup",
          recoveryTimeout);
    } catch (Exception t) {
      status = RecoveryStatus.FAILED;
      LOG.errorf(t, "Worker execution recovery failed — proceeding with startup");
    } finally {
      executor.shutdownNow();
    }
  }

  public RecoveryStatus getRecoveryStatus() {
    return status;
  }

  @Override
  public int priority() {
    return 22;
  }

  @Override
  public void recover() {
    triggerRecovery();
  }
}
