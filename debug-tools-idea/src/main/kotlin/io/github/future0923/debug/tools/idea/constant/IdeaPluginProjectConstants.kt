package io.github.future0923.debug.tools.idea.constant

import io.github.future0923.debug.tools.base.constants.ProjectConstants

/**
 * IDEA 插件侧使用的本地路径、Scratch 根和资源常量。
 */
object IdeaPluginProjectConstants {
    const val AGENT_JAR_PATH: String = "/lib/debug-tools-agent-" + ProjectConstants.VERSION + ".jar"
    const val AGENT_TMP_PREFIX: String = "debug-tools-agent-"
    const val PARAM_FILE: String = "/.idea/DebugTools/agent.json"
    const val METHOD_AROUND_DIR: String = "/.idea/DebugTools/MethodAround/"
    const val IGNORE_STATIC_FIELD_DIR: String = "/.idea/DebugTools/IgnoreStaticField/"
    const val IGNORE_SQL_CONFIG_DIR: String = "/.idea/DebugTools/IgnoreSqlConfig/"
    const val SCRATCH_PATH: String = "/debug-tools-plugins"
    const val ROOT_TYPE_ID: String = "DebugToolsPlugin"
    const val ROOT_TYPE_DISPLAY_NAME: String = "Debug Tools Plugins"
    const val GROOVY_CONSOLE_FILE: String = "groovy/console.groovy"
}
