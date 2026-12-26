package io.github.future0923.debug.tools.idea.utils

import com.intellij.debugger.ui.HotSwapUI
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.task.ProjectTaskManager
import java.lang.reflect.Proxy

/** 通过公开 HotSwap 接口的反射边界隐藏 DebuggerSession 内部类型。 */
internal object DebugToolsHotSwapCompat {
    /** 独立观察编译，并只对选中的会话重载；禁止本次编译自动重载其他会话。 */
    fun start(project: Project, session: Any, compile: Boolean, stage: (String) -> Unit, done: (String, String?) -> Unit): Disposable {
        // CheckedDisposable 在最低支持版本已存在，直接跟踪自身释放状态。
        val lifetime = Disposer.newCheckedDisposable("DebugTools MCP HotSwap")
        Disposer.register(project, lifetime)
        val ui = HotSwapUI.getInstance(project)
        fun reload() {
            if (project.isDisposed || lifetime.isDisposed) return
            stage("RELOADING")
            runCatching { reload(ui, session) { status -> done(status, null) } }
                .onFailure { done("FAILED", it.cause?.message ?: it.message) }
        }
        try {
            // 先检查回调能力，避免不支持的平台执行了重载却无法确认结果。
            callbackMethod(ui, session)
            if (!compile) {
                reload()
            } else {
                val context = DebugToolsTaskCompat.createContext()
                val add = ui.javaClass.methods.firstOrNull { it.name == "addListener" && it.parameterCount == 1 }
                    ?: error("HotSwap compilation veto API is unavailable")
                val type = add.parameterTypes[0]
                val veto = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                    when (method.name) {
                        "shouldHotSwap" -> args?.firstOrNull() !== context
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> proxy === args?.firstOrNull()
                        "toString" -> "DebugTools compilation scope"
                        else -> null
                    }
                }
                add.invoke(ui, veto)
                Disposer.register(lifetime, Disposable {
                    ui.javaClass.methods.firstOrNull { it.name == "removeListener" && it.parameterCount == 1 }?.invoke(ui, veto)
                })
                stage("COMPILING")
                val manager = ProjectTaskManager.getInstance(project)
                manager.run(context, manager.createAllModulesBuildTask(true, project)).onSuccess { result ->
                    if (!lifetime.isDisposed) {
                        when {
                            result.isAborted -> done("CANCELLED", "Compilation was cancelled")
                            result.hasErrors() -> done("FAILED", "Compilation failed; inspect IDEA compiler diagnostics")
                            else -> ApplicationManager.getApplication().invokeLater({ reload() }, project.disposed)
                        }
                    }
                }.onError { error -> if (!lifetime.isDisposed) done("FAILED", error.message) }
            }
        } catch (error: Throwable) {
            Disposer.dispose(lifetime)
            throw error
        }
        return lifetime
    }

    /** 保持 callback 的动态代理，不把 debugger.impl 类名写进字节码签名。 */
    internal fun reload(ui: Any, session: Any, done: (String) -> Unit) {
        val method = callbackMethod(ui, session)
        val callbackType = method.parameterTypes[2]
        val callback = Proxy.newProxyInstance(callbackType.classLoader, arrayOf(callbackType)) { proxy, callbackMethod, args ->
            when (callbackMethod.name) {
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> "DebugTools HotSwap completion"
                else -> {
                    val sessions = args?.firstOrNull() as? Collection<*>
                    if (sessions != null && sessions.any { it === session }) {
                        when (callbackMethod.name) {
                            "onSuccess" -> done("SUCCESS")
                            "onFailure" -> done("FAILED")
                            "onCancel" -> done("CANCELLED")
                        }
                    }
                    null
                }
            }
        }
        method.invoke(ui, session, false, callback)
    }

    private fun callbackMethod(ui: Any, session: Any) = ui.javaClass.methods.firstOrNull {
        it.name == "reloadChangedClasses" && it.parameterCount == 3 && it.parameterTypes[0].isInstance(session) &&
            it.parameterTypes[1] == Boolean::class.javaPrimitiveType && it.parameterTypes[2].isInterface
    } ?: error("HotSwap completion callback API is unavailable")
}
