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
package io.github.future0923.debug.tools.hotswap.core.plugin.spring.getbean;

import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.scope.ScopedObject;
import org.springframework.boot.autoconfigure.SampleAutoConfiguration;
import org.springframework.cloud.SampleCloudConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.context.annotation.ScopedProxyMode;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnhancerProxyCreaterTest {

    @Test
    void allowsObjenesisWithoutManifestVersionAndKeepsLegacyExclusions() {
        assertTrue(EnhancerProxyCreater.isObjenesisCompatible(null));
        assertTrue(EnhancerProxyCreater.isObjenesisCompatible("4.3.25.RELEASE"));
        assertFalse(EnhancerProxyCreater.isObjenesisCompatible("4.2.6.RELEASE"));
        assertFalse(EnhancerProxyCreater.isObjenesisCompatible("4.3.0.RELEASE"));
    }

    @Test
    void skipsSpringFrameworkConfigurationsButKeepsApplicationConfigurations() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(
                SampleAutoConfiguration.class, SampleCloudConfiguration.class, ApplicationConfiguration.class)) {
            SampleAutoConfiguration configuration = context.getBean(SampleAutoConfiguration.class);
            assertNotSame(SampleAutoConfiguration.class, configuration.getClass());
            assertFalse(EnhancerProxyCreater.isSupportedCglibProxy(configuration));
            SampleCloudConfiguration cloud = context.getBean(SampleCloudConfiguration.class);
            assertNotSame(SampleCloudConfiguration.class, cloud.getClass());
            assertFalse(EnhancerProxyCreater.isSupportedCglibProxy(cloud));
            assertTrue(EnhancerProxyCreater.isSupportedCglibProxy(context.getBean(ApplicationConfiguration.class)));
        }
    }

    @Test
    void keepsOrdinaryCglibProxiesEvenInBootAutoConfigurationPackage() {
        ProxyFactory factory = new ProxyFactory(new SampleAutoConfiguration(null));
        factory.setProxyTargetClass(true);
        assertTrue(EnhancerProxyCreater.isSupportedCglibProxy(factory.getProxy()));
    }

    @Test
    void leavesTargetLookupToSpringScopedProxy() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(ApplicationConfiguration.class)) {
            Object bean = context.getBean("scopedService");
            assertTrue(bean instanceof ScopedObject);
            assertFalse(EnhancerProxyCreater.isSupportedCglibProxy(bean));
            ScopedObject proxy = (ScopedObject) bean;
            assertNotSame(proxy.getTargetObject(), proxy.getTargetObject());
        }
    }

    @Configuration
    static class ApplicationConfiguration {

        @Bean
        @Scope(value = "prototype", proxyMode = ScopedProxyMode.TARGET_CLASS)
        public ScopedService scopedService() {
            return new ScopedService("value");
        }
    }

    static class ScopedService {
        ScopedService(String value) {
        }
    }
}
