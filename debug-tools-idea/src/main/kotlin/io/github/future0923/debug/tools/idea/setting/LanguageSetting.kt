package io.github.future0923.debug.tools.idea.setting

import com.intellij.DynamicBundle
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.util.Locale

enum class LanguageSetting(
    val bundleKey: String,
    val locale: Locale,
) {
    /**
     * Follow the IDE's language setting
     */
    IDE("setting.language.ide", DynamicBundle.getLocale()),

    /**
     * English
     */
    ENGLISH("setting.language.english", Locale.ENGLISH),

    /**
     * Chinese
     */
    CHINESE("setting.language.chinese", Locale.CHINESE);

    val displayName: String
        get() = DebugToolsBundle.message(bundleKey)
}
