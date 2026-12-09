/*
 * Copyright (C) 2024-2025 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package io.github.future0923.debug.tools.hotswap.core.plugin.mybatis.reload;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MyBatisSpringResourceManagerLocationsTest {

    @TempDir
    Path classpathRoot;

    @Test
    void shouldTreatMissingClasspathPatternRootAsNoMatches() throws Exception {
        try (URLClassLoader appClassLoader = newAppClassLoader()) {
            for (String prefix : new String[]{"classpath:", ""}) {
                assertEquals(0, MyBatisSpringResourceManager.getPathMatchingResourcePatternResolver(
                        appClassLoader, prefix + "META-INF/admin-mybatis-mappings/**/*.xml").length);
            }
        }
    }

    @Test
    void shouldResolveMapperUsingApplicationClassLoaderInsteadOfThreadContext() throws Exception {
        Path mapper = createMapper();
        Thread thread = Thread.currentThread();
        ClassLoader original = thread.getContextClassLoader();
        try (URLClassLoader appClassLoader = newAppClassLoader()) {
            thread.setContextClassLoader(getClass().getClassLoader());
            Resource[] resources = MyBatisSpringResourceManager.getPathMatchingResourcePatternResolver(
                    appClassLoader, "classpath:META-INF/test-mybatis-mappings/**/*.xml");

            assertEquals(1, resources.length);
            assertEquals(mapper.toRealPath(), resources[0].getFile().toPath().toRealPath());
        } finally {
            thread.setContextClassLoader(original);
        }
    }

    @Test
    void shouldKeepFilteringWhenOneConfiguredDirectoryIsMissing() throws Exception {
        Path mapper = createMapper();
        Set<String> locations = MyBatisSpringResourceManager.getMapperLocations();
        Set<String> originalLocations = new HashSet<>(locations);
        try (URLClassLoader appClassLoader = newAppClassLoader()) {
            locations.clear();
            MyBatisSpringResourceManager.addMapperLocations(new String[]{
                    "classpath:META-INF/admin-mybatis-mappings/**/*.xml",
                    "classpath:META-INF/test-mybatis-mappings/**/*.xml"
            });

            assertTrue(MyBatisSpringResourceManager.isInMapperLocations(appClassLoader, mapper.toString()));
            assertFalse(MyBatisSpringResourceManager.isInMapperLocations(appClassLoader,
                    classpathRoot.resolve("unrelated.xml").toString()));
        } finally {
            locations.clear();
            locations.addAll(originalLocations);
        }
    }

    @Test
    void shouldKeepScanningAfterJarMapperInTheSameLocation() throws Exception {
        String directory = "META-INF/test-mybatis-mappings/";
        String location = "classpath*:" + directory + "**/*.xml";
        Path jar = classpathRoot.resolve("Mapper Dependency.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(directory));
            out.closeEntry();
            out.putNextEntry(new JarEntry(directory + "TableColumnMapper.xml"));
            out.closeEntry();
        }
        Path mapper = createMapper();
        Path unrelatedMapper = Files.createFile(classpathRoot.resolve("TableColumnMapper.xml"));

        Set<String> locations = MyBatisSpringResourceManager.getMapperLocations();
        Set<String> originalLocations = new HashSet<>(locations);
        try (URLClassLoader appClassLoader = new URLClassLoader(
                new URL[]{jar.toUri().toURL(), classpathRoot.toRealPath().toUri().toURL()},
                getClass().getClassLoader())) {
            Resource[] resources = MyBatisSpringResourceManager.getPathMatchingResourcePatternResolver(
                    appClassLoader, location);
            assertEquals(2, resources.length);
            assertEquals("jar", resources[0].getURL().getProtocol());
            assertEquals("file", resources[1].getURL().getProtocol());

            locations.clear();
            MyBatisSpringResourceManager.addMapperLocations(new String[]{location});
            assertTrue(MyBatisSpringResourceManager.isInMapperLocations(appClassLoader, mapper.toString()));
            assertFalse(MyBatisSpringResourceManager.isInMapperLocations(appClassLoader, unrelatedMapper.toString()));
        } finally {
            locations.clear();
            locations.addAll(originalLocations);
        }
    }

    @Test
    void shouldPropagateOtherResourceLookupErrors() {
        FileNotFoundException lookupFailure = new FileNotFoundException("classpath lookup failed");
        ClassLoader appClassLoader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                throw lookupFailure;
            }
        };

        assertSame(lookupFailure, assertThrows(IOException.class,
                () -> MyBatisSpringResourceManager.getPathMatchingResourcePatternResolver(
                        appClassLoader, "classpath*:META-INF/test-mybatis-mappings/**/*.xml")));
    }

    private URLClassLoader newAppClassLoader() throws IOException {
        return new URLClassLoader(new URL[]{classpathRoot.toRealPath().toUri().toURL()}, getClass().getClassLoader());
    }

    private Path createMapper() throws IOException {
        Path mapperDirectory = Files.createDirectories(classpathRoot.resolve("META-INF/test-mybatis-mappings"));
        return Files.createFile(mapperDirectory.resolve("TestMapper.xml")).toRealPath();
    }
}
