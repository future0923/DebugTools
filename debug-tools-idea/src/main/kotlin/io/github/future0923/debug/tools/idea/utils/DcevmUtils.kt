package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.projectRoots.Sdk
import io.github.future0923.debug.tools.base.utils.DebugToolsStringUtils
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.regex.Pattern

/**
 * DCEVM 安装检测、安装和卸载工具。
 */
object DcevmUtils {

    fun of(jdkPathString: String?): Installation? {
        if (DebugToolsStringUtils.isBlank(jdkPathString)) {
            return null
        }
        val jdkPath = Paths.get(jdkPathString)
        return try {
            Installation(ConfigurationInfo.current(), jdkPath)
        } catch (e: Exception) {
            null
        }
    }

    fun isDcevmInstalledLikeAltJvm(jdkPathString: String): Boolean {
        val installation = of(jdkPathString) ?: return false
        return installation.isDCEInstalledAltjvm
    }

    /** 优先使用目标 SDK 元数据，避免在 Windows 上执行 WSL 的 Linux java。 */
    fun getJdkVersion(jdkPathString: String, sdkVersion: String? = null): String? {
        parseJavaVersion(sdkVersion)?.let { return it }
        val jdkPath = runCatching { Paths.get(jdkPathString) }.getOrNull() ?: return null
        readReleaseVersion(jdkPath)?.let { return it }
        // WSL 路径缺少元数据时不能退回宿主系统的可执行文件检测。
        if (isWslPath(jdkPathString)) return null
        val installation = of(jdkPathString) ?: return null
        return parseJavaVersion(installation.version)
    }

    /** release 是 JDK 自带的版本元数据，不依赖宿主平台的文件布局或执行能力。 */
    internal fun readReleaseVersion(jdkPath: Path): String? {
        return runCatching {
            val properties = Properties()
            Files.newBufferedReader(jdkPath.resolve("release")).use { properties.load(it) }
            parseJavaVersion(properties.getProperty("JAVA_VERSION"))
        }.getOrNull()
    }

    /** SDK 缓存通常是 java/openjdk version 文本；保留完整版本供既有判断使用。 */
    internal fun parseJavaVersion(value: String?): String? {
        val version = value?.trim()?.let {
            Regex("""^(?:(?:java|openjdk)\s+(?:version\s+)?)?["']?(\d+(?:[._+\-][A-Za-z0-9]+)*)(?=["'\s]|$)""", RegexOption.IGNORE_CASE)
                .find(it)?.groupValues?.get(1)
        } ?: return null
        if (version.substringBefore('.').substringBefore('-').substringBefore('+').toIntOrNull() == 0) return null
        return if (version == "8" || version.startsWith("8.")) "1.$version" else version
    }

    /** 两种 WSL UNC 前缀均由 Windows IDEA 用于定位 Linux SDK。 */
    internal fun isWslPath(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return normalized.startsWith("//wsl$/", ignoreCase = true) ||
                normalized.startsWith("//wsl.localhost/", ignoreCase = true)
    }

    fun isDCEVMPresent(jdkPathString: String): Boolean {
        val installation = of(jdkPathString) ?: return false
        return installation.isDCEInstalled || installation.isDCEInstalledAltjvm
    }

    fun determineDCEVMVersion(projectSdk: Sdk): String? {
        val jdkPathString = projectSdk.homePath ?: return null
        val jdkPath = Paths.get(jdkPathString)
        val installation = Installation(ConfigurationInfo.current(), jdkPath)
        if (installation.isDCEInstalled) {
            return installation.versionDcevm
        } else if (installation.isDCEInstalledAltjvm) {
            return installation.versionDcevmAltjvm
        }
        return null
    }

    enum class ConfigurationInfo(
        private val resourcePath32: String?,
        private val resourcePath64: String?,
        val clientPath: String,
        val server32Path: String,
        val dcevm32Path: String,
        val server64Path: String,
        val dcevm64Path: String,
        val javaExecutable: String,
        val libraryName: String
    ) {
        MAC_OS(
            null,
            "bsd_amd64_compiler2",
            "lib/client",
            "lib/server",
            "lib/dcevm",
            "lib/server",
            "lib/dcevm",
            "bin/java",
            "libjvm.dylib"
        ) {
            override fun paths(): Array<String> = arrayOf("/Library/Java/JavaVirtualMachines/")
        },
        LINUX(
            "linux_i486_compiler2",
            "linux_amd64_compiler2",
            "lib/i386/client",
            "lib/i386/server",
            "lib/i386/dcevm",
            "lib/amd64/server",
            "lib/amd64/dcevm",
            "bin/java",
            "libjvm.so"
        ) {
            override fun paths(): Array<String> = arrayOf("/usr/java", "/usr/lib/jvm")
        },
        WINDOWS(
            "windows_i486_compiler2",
            "windows_amd64_compiler2",
            "bin/client",
            "bin/server",
            "bin/dcevm",
            "bin/server",
            "bin/dcevm",
            "bin/java.exe",
            "jvm.dll"
        ) {
            override fun paths(): Array<String> = arrayOf(
                System.getenv("JAVA_HOME") + "/..",
                System.getenv("PROGRAMW6432") + "/JAVA",
                System.getenv("PROGRAMFILES") + "/JAVA",
                System.getenv("PROGRAMFILES(X86)") + "/JAVA",
                System.getenv("SYSTEMDRIVE") + "/JAVA"
            )
        };

        fun getResourcePath(bit64: Boolean): String? = if (bit64) resourcePath64 else resourcePath32

        fun getServerPath(bit64: Boolean): String = if (bit64) server64Path else server32Path

        val backupLibraryName: String
            get() = "$libraryName.backup"

        open fun paths(): Array<String> = emptyArray()

        fun isJRE(directory: Path): Boolean {
            if (Files.isDirectory(directory)) {
                if (!Files.exists(directory.resolve(javaExecutable))) {
                    return false
                }

                val client = directory.resolve(clientPath)
                if (Files.exists(client)) {
                    if (!Files.exists(client.resolve(libraryName))) {
                        return Files.exists(client.resolve(backupLibraryName))
                    }
                }

                val server = directory.resolve(server64Path)
                if (Files.exists(server)) {
                    if (!Files.exists(server.resolve(libraryName))) {
                        return Files.exists(server.resolve(backupLibraryName))
                    }
                }
                return true
            }
            return false
        }

        fun isJDK(directory: Path): Boolean {
            if (Files.isDirectory(directory)) {
                val jreDir = directory.resolve(jreDirectory)
                return isJRE(jreDir)
            }
            return false
        }

        fun executeJava(jreDir: Path, vararg params: String): String {
            val executable = jreDir.resolve(javaExecutable)
            val commands = arrayOfNulls<String>(params.size + 1)
            System.arraycopy(params, 0, commands, 1, params.size)
            commands[0] = executable.toAbsolutePath().toString()
            val process = Runtime.getRuntime().exec(commands)

            val result = StringBuilder()
            process.errorStream.use { inputStream ->
                BufferedReader(InputStreamReader(inputStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        result.append(line)
                        result.append('\n')
                    }
                }
            }
            return result.toString()
        }

        fun isDCEInstalled(dir: Path, altjvm: Boolean): Boolean {
            val jreDir = if (isJDK(dir)) dir.resolve("jre") else dir

            if (altjvm) {
                val altvm32Path = jreDir.resolve(dcevm32Path)
                val altvm64Path = jreDir.resolve(dcevm64Path)

                return Files.exists(altvm32Path) || Files.exists(altvm64Path)
            } else {
                val clientPath = jreDir.resolve(clientPath)
                val clientBackup = clientPath.resolve(backupLibraryName)

                var serverPath = jreDir.resolve(server32Path)
                if (!Files.exists(serverPath)) {
                    serverPath = jreDir.resolve(server64Path)
                }
                val serverBackup = serverPath.resolve(backupLibraryName)

                if (Files.exists(clientPath) && Files.exists(serverPath)) {
                    if (Files.exists(clientBackup) != Files.exists(serverBackup)) {
                        throw IllegalStateException(jreDir.toAbsolutePath().toString() + " has invalid state.")
                    }
                }
                return Files.exists(clientBackup) || Files.exists(serverBackup)
            }
        }

        fun getVersionString(jreDir: Path, altjvm: Boolean): String? =
            try {
                if (altjvm) {
                    executeJava(jreDir, "-XXaltjvm=dcevm", "-version")
                } else {
                    executeJava(jreDir, "-version")
                }
            } catch (e: Throwable) {
                e.message
            }

        fun is64Bit(jreDir: Path): Boolean {
            val versionString = getVersionString(jreDir, false)
            return versionString?.contains("64-Bit") == true || versionString?.contains("amd64") == true
        }

        fun getJavaVersion(jreDir: Path): String =
            getVersionHelper(jreDir, ".*(?:java|openjdk) version.*\"(.*)\".*", true, false)

        fun getDCEVersion(jreDir: Path, altjvm: Boolean): String =
            getVersionHelper(jreDir, ".*Dynamic Code Evolution.*build ([^,]+),.*", false, altjvm)

        private fun getVersionHelper(jreDir: Path, regex: String, javaVersion: Boolean, altjvm: Boolean): String {
            var version = getVersionString(jreDir, altjvm).orEmpty()
            version = version.replace("\n".toRegex(), "")
            val matcher = Pattern.compile(regex).matcher(version)

            if (!matcher.matches()) {
                return "Could not get " + (if (javaVersion) "java" else "dce") +
                    "version of " + jreDir.toAbsolutePath() + "."
            }

            version = matcher.replaceFirst("$1")
            return version
        }

        val jreDirectory: String
            get() = "jre"

        companion object {
            fun current(): ConfigurationInfo {
                val os = System.getProperty("os.name").lowercase()

                if (os.contains("windows")) {
                    return WINDOWS
                } else if (os.contains("mac") || os.contains("darwin")) {
                    return MAC_OS
                } else if (os.contains("unix") || os.contains("linux")) {
                    return LINUX
                }
                throw IllegalStateException("OS is unsupported: $os")
            }
        }
    }

    class Installation(config: ConfigurationInfo, path: Path) {

        private val file: Path
        private val config: ConfigurationInfo
        private val isJDKValue: Boolean

        private var installed = false
        private var installedAltjvm = false
        var version: String
            private set
        var versionDcevm: String = ""
            private set
        var versionDcevmAltjvm: String = ""
            private set
        private var is64BitValue = false

        init {
            this.config = config
            file = try {
                path.toRealPath()
            } catch (ex: IOException) {
                throw IllegalArgumentException(path.toAbsolutePath().toString() + " is no JRE or JDK-directory.")
            }

            isJDKValue = config.isJDK(file)
            if (!isJDKValue && !config.isJRE(file)) {
                throw IllegalArgumentException(path.toAbsolutePath().toString() + " is no JRE or JDK-directory.")
            }

            version = config.getJavaVersion(file)
            update()
        }

        fun update() {
            installed = config.isDCEInstalled(file, false)
            versionDcevm = if (installed) config.getDCEVersion(file, false) else ""

            installedAltjvm = config.isDCEInstalled(file, true)
            versionDcevmAltjvm = if (installedAltjvm) config.getDCEVersion(file, true) else ""

            is64BitValue = config.is64Bit(file)
        }

        val path: Path
            get() = file

        fun isJDK(): Boolean = isJDKValue

        fun is64Bit(): Boolean = is64BitValue

        fun installDCE(altjvm: Boolean) {
            Installer(config).install(file, is64BitValue, altjvm)
            update()
        }

        fun uninstallDCE() {
            Installer(config).uninstall(file, is64BitValue)
            installed = false
            installedAltjvm = false
            update()
        }

        val isDCEInstalled: Boolean
            get() = installed

        val isDCEInstalledAltjvm: Boolean
            get() = installedAltjvm

        override fun equals(other: Any?): Boolean {
            if (other == null) {
                return false
            }
            if (javaClass != other.javaClass) {
                return false
            }
            val installation = other as Installation
            return !(file !== installation.file && file != installation.file)
        }

        override fun hashCode(): Int {
            var hash = 5
            hash = 97 * hash + file.hashCode()
            return hash
        }
    }

    class Installer(private val config: ConfigurationInfo) {

        fun install(inputDir: Path, bit64: Boolean, altjvm: Boolean) {
            var dir = inputDir
            if (config.isJDK(dir)) {
                dir = dir.resolve(config.jreDirectory)
            }

            if (!altjvm) {
                val serverPath = dir.resolve(config.getServerPath(bit64))
                if (Files.exists(serverPath)) {
                    installClientServer(serverPath, bit64)
                }

                val clientPath = dir.resolve(config.clientPath)
                if (Files.exists(clientPath) && !bit64) {
                    installClientServer(clientPath, false)
                }
            } else {
                val altjvmPath = dir.resolve(if (bit64) config.dcevm64Path else config.dcevm32Path)
                if (!Files.exists(altjvmPath)) {
                    Files.createDirectory(altjvmPath)
                }
                installClientServer(altjvmPath, bit64)
            }
        }

        fun uninstall(inputDir: Path, bit64: Boolean) {
            var dir = inputDir
            if (config.isJDK(dir)) {
                dir = dir.resolve(config.jreDirectory)
            }

            val serverPath = dir.resolve(config.getServerPath(bit64))
            if (Files.exists(serverPath)) {
                uninstallClientServer(serverPath)
            }

            val clientPath = dir.resolve(config.clientPath)
            if (Files.exists(clientPath) && !bit64) {
                uninstallClientServer(clientPath)
            }

            val dcevm32Path = dir.resolve(config.dcevm32Path)
            if (Files.exists(dcevm32Path)) {
                Files.deleteIfExists(dcevm32Path.resolve(config.libraryName))
                Files.deleteIfExists(dcevm32Path.resolve(config.backupLibraryName))
                Files.delete(dcevm32Path)
            }

            val dcevm64Path = dir.resolve(config.dcevm64Path)
            if (Files.exists(dcevm64Path)) {
                Files.deleteIfExists(dcevm64Path.resolve(config.libraryName))
                Files.deleteIfExists(dcevm64Path.resolve(config.backupLibraryName))
                Files.delete(dcevm64Path)
            }
        }

        fun listInstallations(): List<Installation> = scanPaths(*config.paths())

        fun getConfiguration(): ConfigurationInfo = config

        private fun installClientServer(path: Path, bit64: Boolean) {
            val resource = config.getResourcePath(bit64) + "/product/" + config.libraryName

            val library = path.resolve(config.libraryName)
            val backup = path.resolve(config.backupLibraryName)

            if (Files.exists(library)) {
                Files.move(library, backup)
            }

            try {
                javaClass.classLoader.getResourceAsStream(resource).use { inputStream ->
                    if (inputStream == null) {
                        throw IOException("DCEVM not available for java at '$path'. Missing resource $resource")
                    }
                    Files.copy(inputStream, library)
                }
            } catch (e: Exception) {
                if (Files.exists(backup)) {
                    Files.move(backup, library, StandardCopyOption.REPLACE_EXISTING)
                }
                throw e
            }
        }

        private fun uninstallClientServer(path: Path) {
            val library = path.resolve(config.libraryName)
            val backup = path.resolve(config.backupLibraryName)

            if (Files.exists(backup)) {
                Files.delete(library)
                Files.move(backup, library)
            }
        }

        private fun scanPaths(vararg dirPaths: String): List<Installation> {
            val installations = ArrayList<Installation>()
            for (dirPath in dirPaths) {
                val dir = Paths.get(dirPath)
                if (Files.isDirectory(dir)) {
                    try {
                        Files.newDirectoryStream(dir).use { stream ->
                            scanDirectory(stream, installations)
                        }
                    } catch (ex: Exception) {
                        ex.printStackTrace()
                    }
                }
            }
            return installations
        }

        private fun scanDirectory(stream: DirectoryStream<Path>, installations: MutableList<Installation>) {
            for (path in stream) {
                if (Files.isDirectory(path)) {
                    if (config.isJDK(path) || config.isJRE(path)) {
                        try {
                            val inst = Installation(config, path)
                            if (!installations.contains(inst)) {
                                installations.add(inst)
                            }
                        } catch (ex: Exception) {
                            ex.printStackTrace()
                        }
                    } else {
                        try {
                            Files.newDirectoryStream(path).use { childStream ->
                                scanDirectory(childStream, installations)
                            }
                        } catch (ignore: IOException) {
                        }
                    }
                }
            }
        }
    }
}
