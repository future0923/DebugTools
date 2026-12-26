package io.github.future0923.debug.tools.idea.search.utils

import com.intellij.openapi.util.io.FileUtil
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PsiTestUtil
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/** 使用真实共享 JAR 校验多模块扫描不会重复返回同一外部 endpoint。 */
class HttpUrlLibraryAggregationTest : HeavyPlatformTestCase() {

    private var originalSearchLibrary = true
    private var libraryDirectory: File? = null

    override fun setUp() {
        super.setUp()
        originalSearchLibrary = DebugToolsGlobalSettingState.getInstance().searchLibrary
        DebugToolsGlobalSettingState.getInstance().searchLibrary = true
    }

    override fun tearDown() {
        try {
            DebugToolsGlobalSettingState.getInstance().searchLibrary = originalSearchLibrary
            libraryDirectory?.let(FileUtil::delete)
        } finally {
            super.tearDown()
        }
    }

    fun testSharedLibraryEndpointIsAggregatedOnceWithoutConsumerModuleName() {
        val secondConsumer = createModule("secondConsumer")
        val libraryJar = createJaxRsLibraryJar()
        PsiTestUtil.addLibrary(module, "shared-jax-rs", libraryJar.parent, libraryJar.name)
        PsiTestUtil.addLibrary(secondConsumer, "shared-jax-rs", libraryJar.parent, libraryJar.name)

        val requests = HttpUrlUtils.getAllRequest(project)["/library/items"].orEmpty().toList()

        assertEquals(requests.map { "${it.moduleName}:${it.className}" }.toString(), 1, requests.size)
        val request = requests.single()
        assertNull(request.moduleName)
        assertFalse(request.moduleName == module.name || request.moduleName == secondConsumer.name)
        assertEquals("library.SharedResource", request.ownerQualifiedName)
    }

    private fun createJaxRsLibraryJar(): File {
        val root = Files.createTempDirectory("debug-tools-jax-rs-library").toFile()
        libraryDirectory = root
        val sourceRoot = File(root, "src")
        val classesRoot = File(root, "classes")
        val pathFile = writeJavaSource(
            sourceRoot,
            "jakarta/ws/rs/Path.java",
            """
                package jakarta.ws.rs;

                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;

                @Target({ElementType.TYPE, ElementType.METHOD})
                @Retention(RetentionPolicy.RUNTIME)
                public @interface Path {
                    String value();
                }
            """.trimIndent(),
        )
        val getFile = writeJavaSource(
            sourceRoot,
            "jakarta/ws/rs/GET.java",
            """
                package jakarta.ws.rs;

                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;

                @Target(ElementType.METHOD)
                @Retention(RetentionPolicy.RUNTIME)
                public @interface GET {
                }
            """.trimIndent(),
        )
        val resourceFile = writeJavaSource(
            sourceRoot,
            "library/SharedResource.java",
            """
                package library;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                @Path("/library")
                public class SharedResource {
                    @GET
                    @Path("items")
                    public void items() {
                    }
                }
            """.trimIndent(),
        )

        classesRoot.mkdirs()
        val compilerProcess = ProcessBuilder(
            findJavacExecutable().path,
            "-d",
            classesRoot.path,
            pathFile.path,
            getFile.path,
            resourceFile.path,
        ).redirectErrorStream(true).start()
        val compilerOutput = compilerProcess.inputStream.bufferedReader().use { it.readText() }
        val exitCode = compilerProcess.waitFor()
        assertEquals("Failed to compile the shared JAX-RS test library: $compilerOutput", 0, exitCode)

        val libraryJar = File(root, "shared-jax-rs.jar")
        JarOutputStream(FileOutputStream(libraryJar)).use { output ->
            classesRoot.walkTopDown()
                .filter(File::isFile)
                .forEach { classFile ->
                    val entryName = classFile.relativeTo(classesRoot).path.replace(File.separatorChar, '/')
                    output.putNextEntry(JarEntry(entryName))
                    classFile.inputStream().use { input -> input.copyTo(output) }
                    output.closeEntry()
                }
        }
        return libraryJar
    }

    /** 优先使用测试 JVM 自身 JDK，JAVA_HOME 仅作为最后兜底。 */
    private fun findJavacExecutable(): File {
        val javaHome = File(System.getProperty("java.home"))
        val executableName = if (System.getProperty("os.name").startsWith("Windows")) "javac.exe" else "javac"
        val candidates = buildList {
            add(File(javaHome, "bin/$executableName"))
            javaHome.parentFile?.let { parent -> add(File(parent, "bin/$executableName")) }
            System.getenv("PATH")
                ?.split(File.pathSeparatorChar)
                ?.filter(String::isNotBlank)
                ?.forEach { pathEntry -> add(File(pathEntry, executableName)) }
            System.getenv("JAVA_HOME")
                ?.takeIf(String::isNotBlank)
                ?.let { environmentJavaHome -> add(File(environmentJavaHome, "bin/$executableName")) }
        }.distinctBy(File::getAbsolutePath)

        return candidates.firstOrNull { candidate ->
            Files.exists(candidate.toPath()) && Files.isExecutable(candidate.toPath())
        } ?: error(
            "Cannot find executable javac. Checked: " + candidates.joinToString { candidate ->
                "${candidate.path} (exists=${Files.exists(candidate.toPath())}, " +
                    "executable=${Files.isExecutable(candidate.toPath())})"
            },
        )
    }

    private fun writeJavaSource(root: File, relativePath: String, content: String): File {
        val file = File(root, relativePath)
        file.parentFile.mkdirs()
        file.writeText(content)
        return file
    }
}
