package io.github.future0923.debug.tools.idea.camel

/**
 * 命名风格转换工具类
 * 修复了单字母、中文、复杂缩写及死循环等问题
 *
 * @author future0923
 */
object Conversion {

    private enum class CaseFormat {
        CAMEL,
        LOWER_SNAKE,
        UPPER_SNAKE,
        KEBAB,
        PASCAL,
        SPACE,
        PASCAL_SPACE,
    }

    private val allFormats = listOf(
        CaseFormat.CAMEL,
        CaseFormat.LOWER_SNAKE,
        CaseFormat.UPPER_SNAKE,
        CaseFormat.KEBAB,
        CaseFormat.PASCAL,
        CaseFormat.SPACE,
        CaseFormat.PASCAL_SPACE,
    )

    fun transform(
        text: String?,
        usePascalCaseWithSpace: Boolean,
        useSpaceCase: Boolean,
        useKebabCase: Boolean,
        useUpperSnakeCase: Boolean,
        usePascalCase: Boolean,
        useCamelCase: Boolean,
        useLowerSnakeCase: Boolean,
    ): String {
        if (text == null || text.trim().isEmpty()) {
            return text ?: ""
        }

        var prefix = ""
        var suffix = ""
        val prefixMatcher = Regex("^\\W+").find(text)
        if (prefixMatcher != null) {
            prefix = prefixMatcher.value
        }
        val suffixMatcher = Regex("\\W+$").find(text)
        if (suffixMatcher != null) {
            suffix = suffixMatcher.value
        }

        val coreText = text.substring(prefix.length, text.length - suffix.length)
        if (coreText.isEmpty()) {
            return text
        }

        val words = splitIntoWords(coreText)
        if (words.isEmpty()) {
            return text
        }

        val currentFormat = detectFormat(coreText)
        val enabledFormats = buildList {
            if (useCamelCase) add(CaseFormat.CAMEL)
            if (useLowerSnakeCase) add(CaseFormat.LOWER_SNAKE)
            if (useUpperSnakeCase) add(CaseFormat.UPPER_SNAKE)
            if (useKebabCase) add(CaseFormat.KEBAB)
            if (usePascalCase) add(CaseFormat.PASCAL)
            if (useSpaceCase) add(CaseFormat.SPACE)
            if (usePascalCaseWithSpace) add(CaseFormat.PASCAL_SPACE)
        }

        if (enabledFormats.isEmpty()) {
            return text
        }

        val targetFormat = getNextEnabledFormat(currentFormat, enabledFormats)
        val result = applyFormat(words, targetFormat)
        return prefix + result + suffix
    }

    private fun splitIntoWords(input: String): List<String> {
        val regex = "(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|[\\s\\-_]+".toRegex()
        return input.split(regex)
            .filter { it.isNotEmpty() }
            .map { it.lowercase() }
    }

    private fun detectFormat(input: String): CaseFormat {
        if (input.contains(" ")) {
            return if (input[0].isUpperCase()) CaseFormat.PASCAL_SPACE else CaseFormat.SPACE
        }
        if (input.contains("-")) return CaseFormat.KEBAB
        if (input.contains("_")) {
            return if (input == input.uppercase() && input != input.lowercase()) {
                CaseFormat.UPPER_SNAKE
            } else {
                CaseFormat.LOWER_SNAKE
            }
        }
        if (input[0].isUpperCase()) return CaseFormat.PASCAL
        return CaseFormat.CAMEL
    }

    private fun getNextEnabledFormat(currentFormat: CaseFormat, enabledFormats: List<CaseFormat>): CaseFormat {
        val currentIndex = allFormats.indexOf(currentFormat)
        for (i in 1..allFormats.size) {
            val next = allFormats[(currentIndex + i) % allFormats.size]
            if (next in enabledFormats) {
                return next
            }
        }
        return enabledFormats[0]
    }

    private fun applyFormat(words: List<String>, format: CaseFormat): String {
        return when (format) {
            CaseFormat.CAMEL -> toCamelCase(words)
            CaseFormat.PASCAL -> words.joinToString("") { capitalize(it) }
            CaseFormat.LOWER_SNAKE -> words.joinToString("_")
            CaseFormat.UPPER_SNAKE -> words.joinToString("_").uppercase()
            CaseFormat.KEBAB -> words.joinToString("-")
            CaseFormat.SPACE -> words.joinToString(" ")
            CaseFormat.PASCAL_SPACE -> words.joinToString(" ") { capitalize(it) }
        }
    }

    private fun toCamelCase(words: List<String>): String {
        if (words.isEmpty()) return ""
        return buildString {
            append(words[0])
            for (i in 1 until words.size) {
                append(capitalize(words[i]))
            }
        }
    }

    private fun capitalize(s: String): String {
        if (s.isEmpty()) return s
        return s.substring(0, 1).uppercase() + s.substring(1)
    }
}
