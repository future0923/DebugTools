package io.github.future0923.debug.tools.idea.utils;

import com.intellij.openapi.actionSystem.DataKey;

/**
 * 用 Java 调用老版本稳定存在的平台静态方法，避免 Kotlin 生成 Companion 字节码引用。
 */
public final class DebugToolsActionSystemCompat {

    private DebugToolsActionSystemCompat() {
    }

    public static <T> DataKey<T> dataKey(String name) {
        return DataKey.create(name);
    }
}
