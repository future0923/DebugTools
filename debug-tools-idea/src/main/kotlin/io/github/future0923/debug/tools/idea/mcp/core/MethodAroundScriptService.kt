package io.github.future0923.debug.tools.idea.mcp.core

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.utils.DebugToolsDigestUtil
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/** Reads the Method Around files that are saved by the IDEA UI. */
internal object MethodAroundScriptService {

    data class ScriptSummary(
        val name: String,
        val sizeBytes: Long,
        val modifiedAt: Long,
    )

    data class ScriptContent(
        val name: String,
        val content: String,
        val identity: String,
        val sizeBytes: Long,
        val modifiedAt: Long,
    )

    fun list(project: Project): List<ScriptSummary> {
        val directory = directory(project) ?: return emptyList()
        if (!Files.isDirectory(directory)) {
            return emptyList()
        }
        return Files.list(directory).use { stream ->
            stream
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".java") }
                .toList()
                .mapNotNull { path -> summary(path) }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
    }

    fun read(project: Project, name: String): Result<ScriptContent> {
        val safeName = validateName(name).getOrElse { return Result.failure(it) }
        val directory = directory(project)
            ?: return Result.failure(IllegalStateException("Project has no base path"))
        val path = directory.resolve("$safeName.java").normalize()
        if (path.parent != directory || !Files.isRegularFile(path)) {
            return Result.failure(NoSuchFileException("Method Around script not found: $safeName"))
        }
        return runCatching {
            val content = Files.readString(path, StandardCharsets.UTF_8)
            val attributes = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes::class.java)
            ScriptContent(
                name = safeName,
                content = content,
                identity = DebugToolsDigestUtil.md5(content),
                sizeBytes = attributes.size(),
                modifiedAt = attributes.lastModifiedTime().toMillis(),
            )
        }
    }

    fun resolveContent(project: Project, name: String?): Result<ScriptContent?> {
        if (name.isNullOrBlank()) {
            return Result.success(null)
        }
        return read(project, name)
    }

    private fun summary(path: Path): ScriptSummary? {
        return runCatching {
            val attributes = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes::class.java)
            ScriptSummary(
                name = path.fileName.toString().removeSuffix(".java"),
                sizeBytes = attributes.size(),
                modifiedAt = attributes.lastModifiedTime().toMillis(),
            )
        }.getOrNull()
    }

    private fun directory(project: Project): Path? {
        val basePath = project.basePath?.takeIf { it.isNotBlank() } ?: return null
        return Path.of(basePath).resolve(IdeaPluginProjectConstants.METHOD_AROUND_DIR.removePrefix("/"))
            .normalize()
    }

    private fun validateName(name: String): Result<String> {
        val normalized = name.trim()
        if (normalized.isEmpty() || normalized == "." || normalized == ".." ||
            normalized.contains('/') || normalized.contains('\\') || normalized.contains('\u0000') ||
            normalized.endsWith(".java", ignoreCase = true)
        ) {
            return Result.failure(IllegalArgumentException("Invalid Method Around script name: $name"))
        }
        return Result.success(normalized)
    }

    private class NoSuchFileException(message: String) : java.io.FileNotFoundException(message)
}
