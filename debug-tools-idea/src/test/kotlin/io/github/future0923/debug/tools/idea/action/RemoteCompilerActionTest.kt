package io.github.future0923.debug.tools.idea.action

import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * 校验右键远程编译热部署动作能把当前 Java 文件转换成 agent 请求包。
 */
class RemoteCompilerActionTest : BasePlatformTestCase() {

    fun testBuildRemoteCompilePacketUsesConnectionAndJavaClassName() {
        val content = """
            package demo;

            public class TestController {
            }
        """.trimIndent()

        val packet = RemoteCompilerAction.buildRemoteCompilePacket(
            connectionId = "connection-a",
            classLoaderIdentity = "loader-a",
            fileName = "TestController.java",
            content = content,
        )

        assertNotNull(packet)
        assertEquals("connection-a", packet!!.connectionId)
        assertEquals("loader-a", packet.identity)
        assertEquals(content, packet.filePathContentMap["demo.TestController"])
    }

    fun testBuildRemoteCompilePacketReturnsNullWithoutPackageName() {
        val packet = RemoteCompilerAction.buildRemoteCompilePacket(
            connectionId = "connection-a",
            classLoaderIdentity = "loader-a",
            fileName = "TestController.java",
            content = "public class TestController {}",
        )

        assertNull(packet)
    }
}
