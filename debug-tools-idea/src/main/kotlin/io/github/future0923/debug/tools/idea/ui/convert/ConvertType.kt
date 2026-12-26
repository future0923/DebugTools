package io.github.future0923.debug.tools.idea.ui.convert

import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle

/**
 * @author future0923
 */
enum class ConvertType(
    private val titleKey: String,
    private val okButtonTextKey: String,
    private val descriptionKey: String,
) {

    IMPORT("convert.type.import.title", "convert.type.import.ok.button.text", "convert.type.import.description"),

    EXPORT("convert.type.export.title", "convert.type.export.ok.button.text", "convert.type.export.description"),
    ;

    val title: String
        get() = DebugToolsBundle.message(titleKey)

    val okButtonText: String
        get() = DebugToolsBundle.message(okButtonTextKey)

    val description: String
        get() = DebugToolsBundle.message(descriptionKey)
}
