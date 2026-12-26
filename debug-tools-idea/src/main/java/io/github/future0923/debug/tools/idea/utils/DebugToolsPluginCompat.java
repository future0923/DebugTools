package io.github.future0923.debug.tools.idea.utils;

import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.openapi.extensions.PluginId;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;

/**
 * IntelliJ 插件相关 API 的兼容访问桥。
 * <p>
 * MCP 集成需要在运行时探测 `com.intellij.mcpServer` 插件是否存在并启用。
 * 这些平台 API 在不同 IDE 版本上可能有废弃、内部实现或 Kotlin 字节码差异，
 * 所以集中放在 Java 类中用稳定 Java-style 调用和反射兜底，避免业务 Kotlin
 * 代码生成旧 IDE 不认识的 companion/extension 引用。
 */
public final class DebugToolsPluginCompat {

    /**
     * 工具类不允许实例化。
     */
    private DebugToolsPluginCompat() {
    }

    /**
     * 创建平台插件 ID。
     * <p>
     * 统一放在 Java 兼容桥里，避免 Kotlin 业务代码使用新版平台可能生成
     * 额外 companion/extension 字节码引用的写法。
     */
    public static PluginId pluginId(String id) {
        return PluginId.getId(id);
    }

    /**
     * 通过反射读取插件描述。
     * <p>
     * MCP 集成需要判断 `com.intellij.mcpServer` 是否存在，但业务代码不能直接
     * 链接 `PluginManagerCore` 内部 API。这里把反射集中在兼容桥中，找不到类、
     * 方法或插件时返回 null，让调用方按“当前 IDE 不支持 MCP Server”处理。
     */
    @Nullable
    public static IdeaPluginDescriptor pluginDescriptor(String id) {
        try {
            Class<?> pluginManagerCore = Class.forName("com.intellij.ide.plugins.PluginManagerCore");
            Object descriptor = pluginManagerCore
                    .getMethod("getPlugin", PluginId.class)
                    .invoke(null, pluginId(id));
            return descriptor instanceof IdeaPluginDescriptor ? (IdeaPluginDescriptor) descriptor : null;
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException | InvocationTargetException ignored) {
            return null;
        }
    }

    /**
     * 通过反射判断插件是否启用。
     * <p>
     * 不同平台版本的插件描述启用状态 API 可能有废弃或二进制差异。
     * 如果反射失败，默认按启用处理，后续 classloader/API 加载失败仍会被
     * MCP 注册入口捕获并记录 warning。
     */
    public static boolean isEnabled(IdeaPluginDescriptor descriptor) {
        try {
            Object value = descriptor.getClass().getMethod("isEnabled").invoke(descriptor);
            return Boolean.TRUE.equals(value);
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException ignored) {
            return true;
        }
    }
}
