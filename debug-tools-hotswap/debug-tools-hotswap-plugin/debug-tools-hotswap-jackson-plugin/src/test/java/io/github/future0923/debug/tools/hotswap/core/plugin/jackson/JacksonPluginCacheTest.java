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
package io.github.future0923.debug.tools.hotswap.core.plugin.jackson;

import io.github.future0923.debug.tools.hotswap.core.annotation.LoadEvent;
import io.github.future0923.debug.tools.hotswap.core.annotation.OnClassLoadEvent;
import javassist.ClassPool;
import javassist.CtClass;
import javassist.Loader;
import javassist.LoaderClassPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

import java.lang.reflect.Method;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class JacksonPluginCacheTest {

    @Test
    void shouldInvalidateLegacyJackson2SerializerSnapshot() throws Exception {
        verifyCacheClear("com.fasterxml.jackson.databind", "JsonSerializer");
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_17)
    void shouldInvalidateJackson315SerializerSnapshot() throws Exception {
        verifyCacheClear("tools.jackson.databind", "ValueSerializer");
    }

    @Test
    void shouldNotInjectCacheClearingIntoReadOnlySnapshotClasses() {
        String snapshotClass = ".databind.ser.impl.ReadOnlyClassToSerializerMap";
        for (Method method : JacksonPlugin.class.getDeclaredMethods()) {
            OnClassLoadEvent event = method.getAnnotation(OnClassLoadEvent.class);
            if (event == null) {
                continue;
            }
            for (LoadEvent loadEvent : event.events()) {
                if (loadEvent == LoadEvent.DEFINE) {
                    assertFalse(Pattern.matches(event.classNameRegexp(), "com.fasterxml.jackson" + snapshotClass), method.getName());
                    assertFalse(Pattern.matches(event.classNameRegexp(), "tools.jackson" + snapshotClass), method.getName());
                }
            }
        }
    }

    private void verifyCacheClear(String pkg, String serializerName) throws Exception {
        ClassLoader parent = getClass().getClassLoader();
        ClassPool pool = new ClassPool(true);
        pool.appendClassPath(new LoaderClassPath(parent));
        CtClass cacheBytecode = pool.get(pkg + ".ser.SerializerCache");
        try {
            JacksonPlugin.addSerializerCacheClearMethod(cacheBytecode);
            Loader loader = new Loader(parent, pool);
            Class<?> cacheClass = loader.loadClass(cacheBytecode.getName());
            Object cache = cacheClass.getConstructor().newInstance();
            Object serializer = loader.loadClass(pkg + ".ser.std.ToStringSerializer").getField("instance").get(null);
            Method addTyped = cacheClass.getMethod("addTypedSerializer", Class.class, loader.loadClass(pkg + "." + serializerName));
            Method getSnapshot = cacheClass.getMethod("getReadOnlyLookupMap");
            addTyped.invoke(cache, String.class, serializer);
            Object originalSnapshot = getSnapshot.invoke(cache);
            Method findTyped = originalSnapshot.getClass().getMethod("typedValueSerializer", Class.class);
            assertSame(serializer, findTyped.invoke(originalSnapshot, String.class));

            cacheClass.getMethod(JacksonPlugin.CLEAR_CACHE_METHOD).invoke(cache);

            Object freshSnapshot = getSnapshot.invoke(cache);
            assertEquals(0, cacheClass.getMethod("size").invoke(cache));
            assertNotSame(originalSnapshot, freshSnapshot);
            assertNull(findTyped.invoke(freshSnapshot, String.class));
            assertSame(serializer, findTyped.invoke(originalSnapshot, String.class));

            addTyped.invoke(cache, String.class, serializer);
            assertSame(serializer, findTyped.invoke(getSnapshot.invoke(cache), String.class));
        } finally {
            cacheBytecode.detach();
        }
    }
}
