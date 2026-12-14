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

import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.jboss.logging.Logger;

/**
 * Triggers YAML case definition registration at {@code @Priority(15)} — before schedulers (20) and
 * worker recovery (22). This ensures {@link io.casehub.engine.common.spi.CaseDefinitionRegistry}
 * has all YAML-defined cases available when recovery looks up bindings for side-effect
 * classification.
 *
 * <p>The platform's {@code ClasspathBootstrap} fires later at default priority and is a no-op for
 * already-registered definitions.
 */
@ApplicationScoped
public class EarlyDefinitionBootstrap {

  private static final Logger LOG = Logger.getLogger(EarlyDefinitionBootstrap.class);

  private final CaseYamlRegistrar caseYamlRegistrar;

  @Inject
  public EarlyDefinitionBootstrap(CaseYamlRegistrar caseYamlRegistrar) {
    this.caseYamlRegistrar = caseYamlRegistrar;
  }

  void onStart(@Observes @Priority(15) StartupEvent event) {
    int count = scanAndRegister();
    if (count > 0) {
      LOG.infof(
          "EarlyDefinitionBootstrap: registered %d YAML definition(s) before recovery", count);
    }
  }

  int scanAndRegister() {
    int count = 0;
    ClassLoader cl = Thread.currentThread().getContextClassLoader();
    for (String path : caseYamlRegistrar.classpathPaths()) {
      String normalised = path.endsWith("/") ? path : path + "/";
      try {
        Enumeration<URL> resources = cl.getResources(normalised);
        while (resources.hasMoreElements()) {
          URL dirUrl = resources.nextElement();
          count += scanDirectory(dirUrl, normalised, cl);
        }
      } catch (IOException e) {
        LOG.warnf("Failed to scan classpath path '%s': %s", path, e.getMessage());
      }
    }
    return count;
  }

  private int scanDirectory(URL dirUrl, String basePath, ClassLoader cl) throws IOException {
    int count = 0;
    String protocol = dirUrl.getProtocol();
    if ("file".equals(protocol)) {
      count += scanFileTree(new File(dirUrl.getPath()), basePath, cl);
    } else if ("jar".equals(protocol)) {
      JarURLConnection jarConn = (JarURLConnection) dirUrl.openConnection();
      try (JarFile jarFile = jarConn.getJarFile()) {
        Enumeration<JarEntry> entries = jarFile.entries();
        while (entries.hasMoreElements()) {
          JarEntry entry = entries.nextElement();
          String name = entry.getName();
          if (!entry.isDirectory() && name.startsWith(basePath) && isYaml(name)) {
            registerResource(name, cl);
            count++;
          }
        }
      }
    }
    return count;
  }

  private int scanFileTree(File dir, String basePath, ClassLoader cl) {
    int count = 0;
    File[] files = dir.listFiles();
    if (files == null) return 0;
    for (File file : files) {
      if (file.isDirectory()) {
        count += scanFileTree(file, basePath + file.getName() + "/", cl);
      } else if (isYaml(file.getName())) {
        registerResource(basePath + file.getName(), cl);
        count++;
      }
    }
    return count;
  }

  private void registerResource(String resourcePath, ClassLoader cl) {
    try (InputStream is = cl.getResourceAsStream(resourcePath)) {
      if (is != null) {
        caseYamlRegistrar.register(resourcePath, is);
      }
    } catch (Exception e) {
      LOG.warnf("Failed to register YAML resource '%s': %s", resourcePath, e.getMessage());
    }
  }

  private boolean isYaml(String name) {
    return name.endsWith(".yaml") || name.endsWith(".yml");
  }
}
