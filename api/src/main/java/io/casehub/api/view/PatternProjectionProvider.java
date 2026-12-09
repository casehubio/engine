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
package io.casehub.api.view;

import io.casehub.api.model.CaseDefinition;
import java.util.List;

/**
 * Projects the coordination patterns declared by a {@link CaseDefinition} into {@link
 * PatternView}s.
 *
 * <p>Pattern workers are contributed by modules that sit above the engine (for example agency), so
 * the engine cannot inspect them directly. Such modules implement this SPI; the engine aggregates
 * every available provider and returns an empty list when none is installed.
 */
public interface PatternProjectionProvider {

  /**
   * @param definition the resolved case definition
   * @return the pattern views this provider recognises in {@code definition}; never {@code null}
   */
  List<PatternView> project(CaseDefinition definition);
}
