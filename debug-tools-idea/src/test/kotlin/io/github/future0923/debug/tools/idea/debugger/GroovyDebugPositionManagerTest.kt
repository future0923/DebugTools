package io.github.future0923.debug.tools.idea.debugger

import com.intellij.debugger.NoDataException
import com.intellij.debugger.SourcePosition
import com.intellij.debugger.engine.DebugProcess
import com.intellij.debugger.engine.jdi.VirtualMachineProxy
import com.intellij.debugger.requests.ClassPrepareRequestor
import com.intellij.debugger.requests.RequestManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.sun.jdi.Location
import com.sun.jdi.ReferenceType
import com.sun.jdi.request.ClassPrepareRequest
import java.lang.reflect.Proxy

/** 覆盖原生 PositionManager 契约、闭包、重复加载和源码定位。 */
class GroovyDebugPositionManagerTest : BasePlatformTestCase() {
    fun testScriptClosureAndOldVersionAreMappedWithoutAffectingOtherFiles() {
        val file = myFixture.addFileToProject("scripts/demo.groovy", "def a = 1\nreturn a\n")
        val position = SourcePosition.createFromLine(file, 1)
        val source = GroovyDebugSource.create(file.virtualFile.url, file.text, "", emptyList())
        val location = fake<Location> { name, args -> when (name) {
            "sourceName" -> source.sourceName
            "lineNumber" -> 2
            else -> null
        } }
        val closure = type(source.sourceName, location)
        val script = type(source.sourceName, location)
        val stale = type("old.groovy", location)
        val vm = fake<VirtualMachineProxy> { name, args -> when (name) {
            "classesByName" -> listOf(script, stale)
            "nestedTypes" -> if (args[0] === script) listOf(closure) else emptyList<ReferenceType>()
            else -> null
        } }
        val patterns = mutableListOf<String>()
        val requestor = ClassPrepareRequestor { _, _ -> }
        val requests = fake<RequestManager> { name, args ->
            if (name == "createClassPrepareRequest") {
                // 保持原 requestor 身份，IDEA 才能在删除断点时清理所有类加载请求。
                assertSame(requestor, args[0])
                patterns.add(args[1] as String)
                fake<ClassPrepareRequest> { _, _ -> null }
            } else null
        }
        val process = fake<DebugProcess> { name, _ -> when (name) {
            "getProject" -> project
            "getVirtualMachineProxy" -> vm
            "getRequestsManager" -> requests
            else -> null
        } }
        val manager = GroovyDebugPositionManager(process)
        try {
            manager.getAllClasses(position)
            fail("Unregistered files must be handled by the native position manager")
        } catch (_: NoDataException) { }
        manager.register(source)
        assertEquals(listOf(script, closure), manager.getAllClasses(position))
        assertEquals(listOf(location), manager.locationsOfLine(script, position))
        assertTrue(manager.locationsOfLine(stale, position).isEmpty())
        assertEquals(2, manager.createPrepareRequests(requestor, position).size)
        assertEquals(listOf(source.classNames.single(), source.classNames.single() + "\$*"), patterns)
        assertEquals(file.virtualFile, manager.getSourcePosition(location)!!.file.virtualFile)
        assertEquals(1, manager.getSourcePosition(location)!!.line)
        manager.clear()
        try {
            manager.getSourcePosition(location)
            fail("Detached sessions must release source mappings")
        } catch (_: NoDataException) { }
    }

    private fun type(sourceName: String, location: Location): ReferenceType = fake { name, args -> when (name) {
        "sourceName" -> sourceName
        "isPrepared" -> true
        "locationsOfLine" -> {
            assertEquals(2, args.last())
            listOf(location)
        }
        else -> null
    } }

    private inline fun <reified T> fake(crossinline answer: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> T::class.java.simpleName
                else -> answer(method.name, args ?: emptyArray())
            }
        } as T
}
