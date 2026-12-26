package io.github.future0923.debug.tools.idea.utils

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** 验证跨 Windows/WSL 的版本识别无需在宿主系统执行目标 java。 */
class DcevmJdkVersionTest {

    @Test
    fun `WSL SDK metadata works without a locally executable JDK`() {
        for (path in listOf("\\\\wsl$\\Ubuntu\\usr\\lib\\jvm\\jdk-21", "//wsl.localhost/Ubuntu/usr/lib/jvm/jdk-21")) {
            assertEquals("21.0.6", DcevmUtils.getJdkVersion(path, "openjdk version \"21.0.6\""))
        }
    }

    @Test
    fun `Linux release file is readable without Windows java exe or JVM DLL`() {
        val jdkHome = Files.createTempDirectory("debug-tools-linux-jdk")
        try {
            Files.writeString(jdkHome.resolve("release"), "JAVA_VERSION=\"17.0.12\"\nOS_NAME=\"Linux\"\n")
            assertEquals("17.0.12", DcevmUtils.getJdkVersion(jdkHome.toString()))
            assertEquals("17.0.12", DcevmUtils.getJdkVersion(jdkHome.toString(), "unrecognized SDK"))
        } finally {
            jdkHome.toFile().deleteRecursively()
        }
    }

    @Test
    fun `SDK version wins over stale release metadata`() {
        val jdkHome = Files.createTempDirectory("debug-tools-jdk")
        try {
            Files.writeString(jdkHome.resolve("release"), "JAVA_VERSION=\"17.0.12\"\n")
            assertEquals("21.0.6", DcevmUtils.getJdkVersion(jdkHome.toString(), "java version \"21.0.6\""))
        } finally {
            jdkHome.toFile().deleteRecursively()
        }
    }

    @Test
    fun `unsupported WSL SDK returns no version instead of a fabricated version`() {
        assertNull(DcevmUtils.getJdkVersion("//wsl.localhost/MissingDistro/missing-jdk", "unknown"))
        assertNull(DcevmUtils.parseJavaVersion("Could not get java version of /jdk-21."))
        assertNull(DcevmUtils.parseJavaVersion("0"))
    }

    @Test
    fun `versions preserve Java 8 and early access semantics`() {
        assertEquals("1.8.0_442", DcevmUtils.parseJavaVersion("java version \"1.8.0_442\""))
        assertEquals("1.8.0_442", DcevmUtils.parseJavaVersion("8.0_442"))
        assertEquals("25-ea+12", DcevmUtils.parseJavaVersion("openjdk version \"25-ea+12\""))
        assertEquals("21.0.6", DcevmUtils.parseJavaVersion("\"21.0.6\""))
        assertNull(DcevmUtils.parseJavaVersion(null))
    }

    @Test
    fun `only WSL UNC paths bypass host executable detection`() {
        assertTrue(DcevmUtils.isWslPath("\\\\WSL.LOCALHOST\\Ubuntu\\usr\\lib\\jvm"))
        assertTrue(DcevmUtils.isWslPath("//wsl$/Ubuntu/usr/lib/jvm"))
        assertFalse(DcevmUtils.isWslPath("C:\\Java\\jdk-21"))
        assertFalse(DcevmUtils.isWslPath("//server/share/jdk"))
        assertFalse(DcevmUtils.isWslPath("/usr/lib/jvm/jdk-21"))
    }
}
