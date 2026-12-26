package io.github.future0923.debug.tools.idea.utils;

import com.intellij.task.ProjectTaskContext;

/** 使用稳定的 Java 无参构造器，避免 Kotlin 默认参数引用新版平台签名。 */
public final class DebugToolsTaskCompat {
    private DebugToolsTaskCompat() { }

    public static ProjectTaskContext createContext() {
        return new ProjectTaskContext();
    }
}
