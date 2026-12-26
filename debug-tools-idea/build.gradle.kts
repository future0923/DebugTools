import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.BuildSearchableOptionsTask
import org.jetbrains.intellij.platform.gradle.tasks.ComposedJarTask
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.DataInputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile

buildscript {
    repositories {
        mavenLocal()
        maven { url = uri("https://maven.aliyun.com/repository/public/") }
        mavenCentral()
    }
}

plugins {
    idea
    id("java")
    id("org.jetbrains.intellij.platform") version "2.10.5"
    kotlin("jvm") version "2.3.0"
}

val pluginVersionString = prop("pluginVersion")
val ideVersion = prop("ideVersion")
val debugToolsEnv = prop("debugToolsEnv")
require(debugToolsEnv == "dev" || debugToolsEnv == "prod") {
    "Property `debugToolsEnv` must be `dev` or `prod`, but was `$debugToolsEnv`"
}
val debugToolsApiBaseUrl = prop("debugTools${debugToolsEnv.capitalized()}ApiBaseUrl").trimEnd('/')
val debugToolsWebBaseUrl = prop("debugTools${debugToolsEnv.capitalized()}WebBaseUrl").trimEnd('/')

group = "io.github.future0923"
version = pluginVersionString

val platformVersion = when {
    // e.g. '2024.1'
    ideVersion.length == 6 -> ideVersion.replace(".", "").substring(2).toInt()
    // e.g. '243.16718.32'
    else -> ideVersion.substringBefore(".").toInt()
}

// 新版 IDEA SDK 需要较新的编译工具链，插件字节码仍以最低支持版本为准。
val buildJavaVersion = if (platformVersion >= 242) 21 else 17
val minimumPlatformVersion = prop("sinceBuild").substringBefore(".").toInt()
val targetJavaVersion = if (minimumPlatformVersion >= 242) 21 else 17

// 两套 Web API 仅供隔离类加载器回归测试，避免 Servlet 与 Jakarta 的 Spring 版本相互覆盖。
val servletWebContextTestRuntime = configurations.create("servletWebContextTestRuntime")
val jakartaWebContextTestRuntime = configurations.create("jakartaWebContextTestRuntime")
dependencies {
    add(servletWebContextTestRuntime.name, "org.springframework:spring-web:5.3.23")
    add(servletWebContextTestRuntime.name, "javax.servlet:javax.servlet-api:4.0.1")
    add(servletWebContextTestRuntime.name, "cn.dev33:sa-token-servlet:1.45.0")
    add(jakartaWebContextTestRuntime.name, "org.springframework:spring-web:6.2.3")
    add(jakartaWebContextTestRuntime.name, "jakarta.servlet:jakarta.servlet-api:6.0.0")
    add(jakartaWebContextTestRuntime.name, "cn.dev33:sa-token-jakarta-servlet:1.45.0")
}

tasks.withType<Test>().configureEach {
    inputs.files(servletWebContextTestRuntime, jakartaWebContextTestRuntime)
    doFirst {
        systemProperty("debugTools.test.servletWebContextClasspath", servletWebContextTestRuntime.asPath)
        systemProperty("debugTools.test.jakartaWebContextClasspath", jakartaWebContextTestRuntime.asPath)
    }
}

allprojects {
    apply {
        plugin("idea")
        plugin("java")
        plugin("org.jetbrains.intellij.platform.module")
    }

    repositories {
        mavenLocal()
        maven { url = uri("https://maven.aliyun.com/repository/public/") }
        mavenCentral()
        intellijPlatform {
            defaultRepositories()
        }
    }

    dependencies {
        intellijPlatform {
            intellijIdeaUltimate(ideVersion)
            testFramework(TestFrameworkType.Platform)
            testFramework(TestFrameworkType.Plugin.Java)

            bundledPlugin("com.intellij.java")

            bundledModule("com.intellij.modules.json")

            // 2024.3 extracted JSON support into a plugin
            if (platformVersion >= 243) {
                bundledPlugin("com.intellij.modules.json")
            }
            pluginVerifier(version = "1.408")
        }
        implementation("io.github.future0923:debug-tools-common:${version}")
        testImplementation("junit:junit:4.13.2")
        // 使用真实注解处理器验证 VO 变化后生成实现能够随关联编译更新。
        testImplementation("org.mapstruct:mapstruct:1.5.5.Final")
        testImplementation("org.mapstruct:mapstruct-processor:1.5.5.Final")
        testRuntimeOnly("org.opentest4j:opentest4j:1.3.0")
    }

    intellijPlatform {
        instrumentCode = false
    }

    configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(buildJavaVersion))
        }
        sourceCompatibility = JavaVersion.toVersion(targetJavaVersion)
        targetCompatibility = JavaVersion.toVersion(targetJavaVersion)
    }

    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(JvmTarget.fromTarget(targetJavaVersion.toString()))
        }
    }

    tasks {
        withType<JavaCompile> {
            sourceCompatibility = targetJavaVersion.toString()
            targetCompatibility = targetJavaVersion.toString()
            options.encoding = "UTF-8"
            options.release.set(targetJavaVersion)
        }

        withType<ProcessResources> {
            inputs.property("debugToolsEnv", debugToolsEnv)
            inputs.property("debugToolsApiBaseUrl", debugToolsApiBaseUrl)
            inputs.property("debugToolsWebBaseUrl", debugToolsWebBaseUrl)
            // 1. 生成构建时间字符串
            val buildDate = LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            filesMatching("**/*.properties") {
                filter(org.apache.tools.ant.filters.EscapeUnicode::class)
            }
            // 1. 将变量注入到 build-info.properties 文件中
            filesMatching("**/build-info.properties") {
                expand(mapOf(
                    "buildDate" to buildDate,
                    "pluginVersion" to pluginVersionString,
                    "sinceBuild" to prop("sinceBuild")
                ))
            }
            filesMatching("**/debug-tools-endpoints.properties") {
                expand(mapOf(
                    "debugToolsEnv" to debugToolsEnv,
                    "debugToolsApiBaseUrl" to debugToolsApiBaseUrl,
                    "debugToolsWebBaseUrl" to debugToolsWebBaseUrl,
                ))
            }
        }
        withType<Test>().configureEach {
            // 显式指定可写目录，避免测试框架回退到 Gradle 的只读 IDEA SDK 缓存。
            val testSystemDirectory = layout.buildDirectory.dir("test-runtime/$name/system")
            val testLogDirectory = layout.buildDirectory.dir("test-runtime/$name/log")
            systemProperty("idea.system.path", testSystemDirectory.get().asFile.absolutePath)
            systemProperty("idea.log.path", testLogDirectory.get().asFile.absolutePath)
            // 脚本目标 JVM 保持使用编译工具链，避免新版 JDI 传入旧 JVM 不支持的 JDWP 参数。
            val scriptDebugJava = project.extensions.getByType<JavaToolchainService>().launcherFor {
                languageVersion.set(JavaLanguageVersion.of(buildJavaVersion))
            }
            doFirst {
                testSystemDirectory.get().asFile.mkdirs()
                testLogDirectory.get().asFile.mkdirs()
                systemProperty("debugTools.test.javaHome", scriptDebugJava.get().metadata.installationPath.asFile.absolutePath)
                // 显式矩阵只影响打包 agent 子进程，测试框架仍使用插件要求的 JDK。
                project.findProperty("debugTools.test.javaHomes")?.let {
                    systemProperty("debugTools.test.javaHomes", it.toString())
                }
            }
            inputs.property("debugTools.test.javaHomes", project.findProperty("debugTools.test.javaHomes")?.toString() ?: "default")
        }
        withType<BuildSearchableOptionsTask> {
            enabled = false
        }
        register<Copy>("movePluginZip") {
            from(layout.buildDirectory.dir("distributions"))
            into(layout.projectDirectory.dir("dist"))
            include("*.zip")
        }
        register<Delete>("cleanPluginZip") {
            delete(fileTree(layout.projectDirectory.dir("dist")) {
                include("*.zip") // 只删除 .zip 文件
            })
        }
    }
}

project(":") {
    apply {
        plugin("java")
        plugin("org.jetbrains.intellij.platform")
    }

    intellijPlatform {

        pluginConfiguration {

            version = pluginVersionString

            ideaVersion {
                sinceBuild.set(prop("sinceBuild"))
//                untilBuild.set(prop("untilBuild"))
            }
        }

        pluginVerification {

            ides {
                prop("ideVersionVerifier")
                    .split(",")
                    .forEach { ide ->
                        val (type, version) = ide.split("-", limit = 2)
                        create(type, version)
                    }
            }

            failureLevel.set(
                listOf(
                    FailureLevel.INTERNAL_API_USAGES,
                    FailureLevel.COMPATIBILITY_PROBLEMS,
                    FailureLevel.OVERRIDE_ONLY_API_USAGES,
                    FailureLevel.NON_EXTENDABLE_API_USAGES,
                    FailureLevel.PLUGIN_STRUCTURE_WARNINGS,
                    FailureLevel.MISSING_DEPENDENCIES,
                    FailureLevel.INVALID_PLUGIN,
                )
            )
        }

    }
}

tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE  // 保留第一个，忽略后续重复
}

// 检查实际主 JAR，防止编译配置变化后再次发布旧 IDEA 无法加载的字节码。
val verifyPluginBytecode = tasks.register("verifyPluginBytecode") {
    group = "verification"
    description = "Checks plugin class files against the minimum supported Java runtime."
    val pluginJar = tasks.named<ComposedJarTask>("composedJar").flatMap { it.archiveFile }
    inputs.file(pluginJar)
    inputs.property("targetJavaVersion", targetJavaVersion)
    inputs.property("pluginVersion", pluginVersionString)
    doLast {
        val maximumMajorVersion = targetJavaVersion + 44
        val violations = mutableListOf<String>()
        ZipFile(pluginJar.get().asFile).use { jar ->
            val agents = jar.entries().asSequence().map { it.name }
                .filter { it.startsWith("lib/debug-tools-agent-") && it.endsWith(".jar") }.toList()
            check(agents == listOf("lib/debug-tools-agent-$pluginVersionString.jar")) {
                "Expected exactly one Agent for $pluginVersionString, found $agents. Build debug-tools-attach first."
            }
            jar.entries().asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".class") }
                // 多版本 JAR 的高版本实现由 JVM 按运行时选择，不限制其字节码版本。
                .filterNot { it.name.startsWith("META-INF/versions/") }
                .forEach { entry ->
                    jar.getInputStream(entry).use { input ->
                        val header = DataInputStream(input)
                        check(header.readInt() == 0xCAFEBABE.toInt()) {
                            "Invalid class file: ${entry.name}"
                        }
                        header.readUnsignedShort()
                        val majorVersion = header.readUnsignedShort()
                        if (majorVersion > maximumMajorVersion) {
                            violations.add("${entry.name}: $majorVersion > $maximumMajorVersion")
                        }
                    }
                }
        }
        check(violations.isEmpty()) {
            "Plugin bytecode exceeds Java $targetJavaVersion (sinceBuild=${prop("sinceBuild")}):\n" +
                violations.joinToString("\n")
        }
    }
}

tasks.named("check") {
    dependsOn(verifyPluginBytecode)
}

tasks.named("build") {
    finalizedBy("movePluginZip")
}

tasks.named("buildPlugin") {
    dependsOn(verifyPluginBytecode)
    doFirst {
        require(debugToolsEnv == "prod") {
            "Release plugin must be built with `-PdebugToolsEnv=prod`."
        }
    }
    finalizedBy("movePluginZip")
}

tasks.named("clean") {
    finalizedBy("cleanPluginZip")
}

fun prop(name: String): String {
    return providers.gradleProperty(name).orNull
        ?: extra.properties[name] as? String
        ?: error("Property `$name` is not defined in gradle.properties")
}

fun String.capitalized(): String {
    return replaceFirstChar { it.uppercaseChar() }
}
