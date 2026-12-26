package io.github.future0923.debug.tools.idea.compiler

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.task.ModuleFilesBuildTask
import com.intellij.task.ProjectTask
import com.intellij.task.ProjectTaskContext
import com.intellij.task.ProjectTaskRunner
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import io.github.future0923.debug.tools.idea.utils.DebugToolsTaskCompat
import org.jetbrains.concurrency.AsyncPromise
import org.jetbrains.concurrency.Promise
import org.mapstruct.Mapper
import org.mapstruct.ap.MappingProcessor
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 验证未修改 Mapper 时的 PSI 依赖补齐，以及原生任务上下文和产物事件的连续性。 */
class MapStructProjectTaskRunnerTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addFileToProject(
            "org/mapstruct/Mapper.java",
            """
            package org.mapstruct;
            public @interface Mapper {
                Class<?>[] uses() default {};
                Class<?> config() default void.class;
            }
            """.trimIndent()
        )
    }

    fun testVoChangeAddsUnmodifiedMapperAndExcludesGeneratedImplementation() {
        val vo = javaFile("UserVO", "public class UserVO { public String password; }")
        val mapper = javaFile("UserMapper", "@org.mapstruct.Mapper public interface UserMapper { UserVO convert(UserVO source); }")
        javaFile("UserMapperImpl", "public class UserMapperImpl implements UserMapper { public UserVO convert(UserVO value) { return value; } }")
        val unrelated = javaFile("OtherMapper", "@org.mapstruct.Mapper public interface OtherMapper { String convert(String value); }")

        val files = mapperFiles(vo)

        assertEquals(setOf(mapper), files)
        assertFalse(files.contains(unrelated))
    }

    fun testMapperUsesDependenciesAreExpandedTransitivelyAndDeduplicated() {
        val vo = javaFile("UserVO", "public class UserVO {}")
        val first = javaFile("FirstMapper", "@org.mapstruct.Mapper(uses = SecondMapper.class) public interface FirstMapper { UserVO convert(UserVO value); }")
        val second = javaFile("SecondMapper", "@org.mapstruct.Mapper(uses = FirstMapper.class) public interface SecondMapper { UserVO convert(UserVO value); }")
        val outer = javaFile("OuterMapper", "@org.mapstruct.Mapper(uses = FirstMapper.class) public interface OuterMapper {}")

        assertEquals(setOf(first, second, outer), mapperFiles(vo))
    }

    fun testBaseVoAndGenericMapperReferencesAreIncluded() {
        val base = javaFile("BaseVO", "public class BaseVO { public String password; }")
        javaFile("UserVO", "public class UserVO extends BaseVO {}")
        javaFile("BaseMapper", "public interface BaseMapper<T> { T convert(T value); }")
        val mapper = javaFile("UserMapper", "@org.mapstruct.Mapper public interface UserMapper extends BaseMapper<UserVO> {}")

        assertEquals(setOf(mapper), mapperFiles(base))
    }

    fun testConfigChangeFindsMapperWithoutEditingMapper() {
        myFixture.addFileToProject("org/mapstruct/MapperConfig.java", "package org.mapstruct; public @interface MapperConfig {}")
        val config = javaFile("SharedConfig", "@org.mapstruct.MapperConfig public interface SharedConfig {}")
        val mapper = javaFile("UserMapper", "@org.mapstruct.Mapper(config = SharedConfig.class) public interface UserMapper {}")

        assertEquals(setOf(mapper), mapperFiles(config))
    }

    fun testUnrelatedJavaFileLeavesOriginalTasksUntouched() {
        val file = javaFile("Unrelated", "public class Unrelated {}")
        val tasks = arrayOf<ProjectTask>(fileTask(file))

        val expanded = DebugToolsReadAction.compute { MapStructProjectTaskRunner.expandTasks(project, tasks) }

        assertSame(tasks, expanded)
    }

    fun testExistingMapperInTaskIsNotDuplicated() {
        val vo = javaFile("UserVO", "public class UserVO {}")
        val mapper = javaFile("UserMapper", "@org.mapstruct.Mapper public interface UserMapper { UserVO convert(UserVO value); }")
        val tasks = arrayOf<ProjectTask>(fileTask(vo, mapper))

        val expanded = DebugToolsReadAction.compute { MapStructProjectTaskRunner.expandTasks(project, tasks) }

        assertSame(tasks, expanded)
    }

    fun testExpandedCompilationRegeneratesRealMapperAfterAddingPasswordToVo() {
        val entity = javaFile("UserEntity", "public class UserEntity { public Long id; public String password; }")
        val vo = javaFile("UserVO", "public class UserVO { public Long id; }")
        val mapper = javaFile("UserMapper", "@org.mapstruct.Mapper public interface UserMapper { UserVO convert(UserEntity source); }")
        val root = Files.createTempDirectory("debugtools-mapstruct-regeneration")
        try {
            compileWithMapStruct(root, listOf(entity, vo, mapper))
            val generated = root.resolve("generated/demo/UserMapperImpl.java")
            assertFalse(Files.readString(generated).contains(".password"))

            // 只改 VO，Mapper 接口没有任何源码修改。
            WriteCommandAction.runWriteCommandAction(project) {
                val documentManager = PsiDocumentManager.getInstance(project)
                val document = documentManager.getDocument(PsiManager.getInstance(project).findFile(vo)!!)!!
                document.setText("package demo; public class UserVO { public Long id; public String password; }")
                documentManager.commitDocument(document)
            }
            val expanded = DebugToolsReadAction.compute {
                MapStructProjectTaskRunner.expandTasks(project, arrayOf(fileTask(vo)))
            }
            val inputs = expanded.flatMap { (it as ModuleFilesBuildTask).files.toList() }
            assertEquals(setOf(vo, mapper), inputs.toSet())
            compileWithMapStruct(root, inputs)

            assertTrue(Files.readString(generated).contains(".password = source.password"))
            URLClassLoader(arrayOf(root.resolve("classes").toUri().toURL()), null).use { loader ->
                val entityType = loader.loadClass("demo.UserEntity")
                val source = entityType.getDeclaredConstructor().newInstance()
                entityType.getField("password").set(source, "hidden_pwd")
                val implementation = loader.loadClass("demo.UserMapperImpl")
                val target = implementation.getMethod("convert", entityType)
                    .invoke(implementation.getDeclaredConstructor().newInstance(), source)
                assertEquals("hidden_pwd", target.javaClass.getField("password").get(target))
            }
        } finally {
            FileUtil.delete(root.toFile())
        }
    }

    fun testDelegatesExpandedFilesWithSameContextAndGeneratedFileEventsOffEdt() {
        val vo = javaFile("UserVO", "public class UserVO {}")
        val mapper = javaFile("UserMapper", "@org.mapstruct.Mapper public interface UserMapper { UserVO convert(UserVO value); }")
        val context = DebugToolsTaskCompat.createContext()
        context.isCollectionOfGeneratedFilesEnabled = true
        val receivedContext = AtomicReference<ProjectTaskContext>()
        val receivedFiles = AtomicReference<Set<VirtualFile>>()
        val background = AtomicBoolean()
        val delegate = object : ProjectTaskRunner() {
            override fun canRun(projectTask: ProjectTask) = projectTask is ModuleFilesBuildTask

            override fun run(project: Project, passedContext: ProjectTaskContext, vararg tasks: ProjectTask): Promise<Result> {
                receivedContext.set(passedContext)
                receivedFiles.set(tasks.flatMap { (it as ModuleFilesBuildTask).files.toList() }.toSet())
                background.set(!ApplicationManager.getApplication().isDispatchThread)
                passedContext.fileGenerated("output", "demo/UserMapperImpl.class")
                return AsyncPromise<Result>().apply {
                    setResult(object : Result {
                        override fun isAborted() = false
                        override fun hasErrors() = false
                    })
                }
            }
        }
        val runners = mutableListOf<ProjectTaskRunner>()
        val runner = MapStructProjectTaskRunner { runners }
        runners.add(runner)
        runners.add(delegate)

        val result = runner.run(project, context, fileTask(vo)).blockingGet(15, TimeUnit.SECONDS)

        assertNotNull(result)
        assertFalse(result!!.hasErrors())
        assertSame(context, receivedContext.get())
        assertEquals(setOf(vo, mapper), receivedFiles.get())
        assertTrue(background.get())
        assertEquals(listOf("demo/UserMapperImpl.class"), context.getGeneratedFilesRelativePaths("output").toList())
        // 保留原生任务管理器的输出目录扫描兜底，防止处理器产物漏报。
        assertFalse(runner.isFileGeneratedEventsSupported)
    }

    fun testExtensionIsRegisteredBeforeNativeJpsRunner() {
        val runners = ProjectTaskRunner.EP_NAME.extensionList
        val ownIndex = runners.indexOfFirst { it is MapStructProjectTaskRunner }
        val jpsIndex = runners.indexOfFirst { it.javaClass.name == "com.intellij.task.impl.JpsProjectTaskRunner" }

        assertTrue(ownIndex >= 0)
        assertTrue(jpsIndex > ownIndex)
    }

    fun testOriginalCompilerErrorsArePreserved() {
        val file = javaFile("Broken", "public class Broken {}")
        val delegate = object : ProjectTaskRunner() {
            override fun canRun(task: ProjectTask) = task is ModuleFilesBuildTask
            override fun run(project: Project, context: ProjectTaskContext, vararg tasks: ProjectTask): Promise<Result> =
                AsyncPromise<Result>().apply {
                    setResult(object : Result {
                        override fun isAborted() = false
                        override fun hasErrors() = true
                    })
                }
        }
        val runners = mutableListOf<ProjectTaskRunner>()
        val runner = MapStructProjectTaskRunner { runners }
        runners.addAll(listOf(runner, delegate))

        val result = runner.run(project, DebugToolsTaskCompat.createContext(), fileTask(file))
            .blockingGet(15, TimeUnit.SECONDS)

        assertNotNull(result)
        assertTrue(result!!.hasErrors())
    }

    /** 所有 PSI 搜索与生产代码使用相同的读访问边界。 */
    private fun mapperFiles(vararg files: VirtualFile) = DebugToolsReadAction.compute {
        MapStructMapperDependencies.findMapperFiles(project, files.toList())
    }

    private fun javaFile(name: String, declaration: String): VirtualFile =
        (myFixture.addFileToProject("demo/$name.java", "package demo; $declaration") as PsiJavaFile).virtualFile

    /** 实际运行 MapStruct javac 处理器，验证扩展文件列表足以更新生成源码和 class。 */
    private fun compileWithMapStruct(root: Path, files: List<VirtualFile>) {
        val sources = Files.createDirectories(root.resolve("sources"))
        val classes = Files.createDirectories(root.resolve("classes"))
        val generated = Files.createDirectories(root.resolve("generated"))
        val inputPaths = files.map { file ->
            val text = DebugToolsReadAction.compute { PsiManager.getInstance(project).findFile(file)!!.text }
            Files.writeString(sources.resolve(file.name), text)
        }
        // 平台测试使用裁剪过的 IDE runtime，编译沿用项目已经配置的独立 JDK。
        val javac = Path.of(System.getProperty("debugTools.test.javaHome"), "bin", "javac")
        val annotationJar = Path.of(com.intellij.util.PathUtil.getJarPathForClass(Mapper::class.java))
        val processorJar = Path.of(com.intellij.util.PathUtil.getJarPathForClass(MappingProcessor::class.java))
        val command = listOf(javac.toString(), "-d", classes.toString(), "-s", generated.toString(),
            "-classpath", "$classes${File.pathSeparator}$annotationJar", "-processorpath", processorJar.toString(),
            "-processor", MappingProcessor::class.java.name) + inputPaths.map(Path::toString)
        val output = root.resolve("javac.log")
        val process = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start()
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            fail("MapStruct javac did not complete in 30 seconds")
        }
        assertEquals(Files.readString(output), 0, process.exitValue())
    }

    private fun fileTask(vararg files: VirtualFile) = object : ModuleFilesBuildTask {
        override fun getFiles() = files.copyOf()
        override fun getModule(): Module = this@MapStructProjectTaskRunnerTest.module
        override fun isIncrementalBuild() = false
        override fun isIncludeDependentModules() = false
        override fun isIncludeRuntimeDependencies() = false
        override fun getPresentableName() = "fixture Java compilation"
    }
}
