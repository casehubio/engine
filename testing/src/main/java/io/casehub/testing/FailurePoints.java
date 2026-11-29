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

/**
 * Operation names for {@link FailureInjector}. Use these constants when arming failures to avoid
 * typos.
 *
 * <pre>{@code
 * injector.failAfter(FailurePoints.CASE_REPO_SAVE, 1);
 * injector.failAlways(FailurePoints.EVENT_LOG_SAVE);
 * }</pre>
 */
public final class FailurePoints {

  public static final String CASE_REPO_SAVE = "CaseInstanceRepository.save";
  public static final String CASE_REPO_UPDATE = "CaseInstanceRepository.update";
  public static final String CASE_REPO_UPDATE_STATE =
      "CaseInstanceRepository.updateStateAndAppendEvent";
  public static final String EVENT_LOG_SAVE = "EventLogRepository.save";

  private FailurePoints() {}
}
