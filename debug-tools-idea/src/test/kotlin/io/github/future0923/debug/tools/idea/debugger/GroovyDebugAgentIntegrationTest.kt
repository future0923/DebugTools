package io.github.future0923.debug.tools.idea.debugger

import com.sun.jdi.Bootstrap
import com.sun.jdi.IntegerValue
import com.sun.jdi.VMDisconnectedException
import com.sun.jdi.event.BreakpointEvent
import com.sun.jdi.event.ClassPrepareEvent
import com.sun.jdi.event.StepEvent
import com.sun.jdi.event.VMDeathEvent
import com.sun.jdi.event.VMDisconnectEvent
import com.sun.jdi.request.EventRequest
import com.sun.jdi.request.StepRequest
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.TimeUnit

/** 用真实 JDWP 验证打包 agent 的行号、断点、变量、单步及重复执行。 */
class GroovyDebugAgentIntegrationTest {
    @Test(timeout = 60000)
    fun `agent scripts stop in statements closures and declared classes across repeated runs`() {
        val agent = Files.list(Path.of("src/main/resources/lib")).use { paths ->
            paths.filter { it.fileName.toString().startsWith("debug-tools-agent-") && it.toString().endsWith(".jar") }
                .findFirst().orElseThrow().toAbsolutePath()
        }
        val testClasses = Path.of(com.intellij.util.PathUtil.getJarPathForClass(GroovyDebugAgentTarget::class.java))
        val kotlin = Path.of(com.intellij.util.PathUtil.getJarPathForClass(Unit::class.java))
        val connector = Bootstrap.virtualMachineManager().defaultConnector()
        val arguments = connector.defaultArguments()
        arguments.getValue("main").setValue(GroovyDebugAgentTarget::class.java.name)
        arguments.getValue("options").setValue("-cp \"$testClasses:$kotlin:$agent\"")
        arguments.getValue("home").setValue(System.getProperty("debugTools.test.javaHome", System.getProperty("java.home")))
        val vm = connector.launch(arguments)
        val process = vm.process()
        try {
            val script = """
                package sample
                def first = 40
                def compute = { int add ->
                    int result = first + add
                    return result
                }
                class Helper { static int twice(int value) {
                    int doubled = value * 2
                    return doubled
                } }
                def answer = compute(2)
                return Helper.twice(answer)
            """.trimIndent()
            val revised = script.replace("40", "41")
            val source = GroovyDebugSource.create("file:///debug/demo.groovy", script, "sample", listOf("sample.Helper"))
            val newSource = GroovyDebugSource.create(source.fileUrl, revised, "sample", listOf("sample.Helper"))
            val sourceNames = setOf(source.sourceName, newSource.sourceName)
            vm.eventRequestManager().createClassPrepareRequest().apply {
                addClassFilter("sample.*")
                setSuspendPolicy(EventRequest.SUSPEND_ALL)
                enable()
            }
            process.outputStream.bufferedWriter().use { writer ->
                for ((name, content) in listOf(source.sourceName to script, source.sourceName to script,
                    newSource.sourceName to revised, "run" to "return 99")) {
                    writer.write(name + "|" + Base64.getEncoder().encodeToString(content.toByteArray()) + "\n")
                }
                writer.write("quit\n")
            }
            val hits = mutableListOf<Pair<String, Int>>()
            val locals = mutableListOf<Int>()
            var stepped = false
            var requestedStep = false
            var finished = false
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45)
            while (!finished && System.nanoTime() < deadline) {
                val events = try { vm.eventQueue().remove(1000) } catch (_: VMDisconnectedException) { break }
                    ?: continue
                for (event in events) {
                    when (event) {
                        is ClassPrepareEvent -> {
                            val type = event.referenceType()
                            if (type.sourceName() in sourceNames) {
                                for (line in listOf(2, 5, 9, 12)) {
                                    for (location in type.locationsOfLine(line)) {
                                        vm.eventRequestManager().createBreakpointRequest(location).apply {
                                            setSuspendPolicy(EventRequest.SUSPEND_ALL)
                                            enable()
                                        }
                                    }
                                }
                            }
                        }
                        is BreakpointEvent -> {
                            val location = event.location()
                            hits.add(location.sourceName() to location.lineNumber())
                            if (location.lineNumber() == 5 || location.lineNumber() == 9) {
                                val frame = event.thread().frame(0)
                                val variable = frame.visibleVariableByName(if (location.lineNumber() == 5) "result" else "doubled")
                                assertNotNull("Local variable metadata must be present", variable)
                                locals.add((frame.getValue(variable) as IntegerValue).value())
                            }
                            if (!requestedStep && location.lineNumber() == 2) {
                                requestedStep = true
                                vm.eventRequestManager().createStepRequest(event.thread(), StepRequest.STEP_LINE, StepRequest.STEP_OVER).apply {
                                    addCountFilter(1)
                                    enable()
                                }
                            }
                        }
                        is StepEvent -> {
                            stepped = event.location().sourceName() in sourceNames && event.location().lineNumber() == 3
                            vm.eventRequestManager().deleteEventRequest(event.request())
                        }
                        is VMDeathEvent, is VMDisconnectEvent -> finished = true
                    }
                }
                if (!finished) events.resume()
            }
            assertTrue("Target JVM should finish", process.waitFor(5, TimeUnit.SECONDS))
            val stdout = process.inputStream.bufferedReader().readText()
            val stderr = process.errorStream.bufferedReader().readText()
            assertEquals("$stdout\n$stderr", 0, process.exitValue())
            for (line in listOf(2, 5, 9, 12)) {
                assertEquals("Original script should stop on line $line twice: $hits", 2, hits.count { it == source.sourceName to line })
                assertEquals("Edited script should stop on line $line: $hits", 1, hits.count { it == newSource.sourceName to line })
            }
            assertEquals(listOf(42, 84, 42, 84, 43, 86), locals)
            assertTrue("Step over should stay mapped to the next Groovy line", stepped)
            assertEquals(2, stdout.lineSequence().count { it == "RESULT:84" })
            assertTrue(stdout.contains("RESULT:86"))
            assertTrue("Ordinary Run remains supported", stdout.contains("RESULT:99"))
        } finally {
            runCatching { vm.dispose() }
            process.destroyForcibly()
        }
    }
}
