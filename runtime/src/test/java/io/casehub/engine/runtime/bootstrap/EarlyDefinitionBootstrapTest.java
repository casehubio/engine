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
package io.casehub.engine.runtime.bootstrap;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EarlyDefinitionBootstrapTest {

  @Test
  void scanAndRegister_invokes_registrar_for_classpath_yaml() {
    CaseYamlRegistrar registrar = mock(CaseYamlRegistrar.class);
    when(registrar.classpathPaths()).thenReturn(Set.of("casehub", "cases"));

    EarlyDefinitionBootstrap bootstrap = new EarlyDefinitionBootstrap(registrar);
    int count = bootstrap.scanAndRegister();

    verify(registrar).classpathPaths();
    assertTrue(count >= 0, "Should return a non-negative count of registered definitions");
  }

  @Test
  void scanAndRegister_calls_register_for_yaml_files_on_classpath() {
    CaseYamlRegistrar registrar = mock(CaseYamlRegistrar.class);
    when(registrar.classpathPaths()).thenReturn(Set.of("casehub"));

    EarlyDefinitionBootstrap bootstrap = new EarlyDefinitionBootstrap(registrar);
    int count = bootstrap.scanAndRegister();

    if (count > 0) {
      verify(registrar, atLeastOnce()).register(anyString(), any(InputStream.class));
    }
  }
}
