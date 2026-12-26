package io.github.future0923.debug.tools.idea.utils;

import com.intellij.debugger.DebuggerManager;
import com.intellij.debugger.engine.DebugProcess;
import com.intellij.xdebugger.breakpoints.XBreakpoint;
import com.intellij.xdebugger.breakpoints.XLineBreakpoint;

import java.lang.reflect.Method;

/** Java Debugger 的断点重建签名涉及实现类，统一在反射边界处理新旧 IDEA 差异。 */
public final class DebugToolsGroovyDebuggerCompat {
    private DebugToolsGroovyDebuggerCompat() {
    }

    /** 必须在 debugger manager thread 上调用；同步装好请求后才允许发送执行脚本的指令。 */
    public static void refreshBreakpoints(DebugProcess process, String fileUrl) throws ReflectiveOperationException {
        Object manager = DebuggerManager.getInstance(process.getProject());
        Object breakpoints = invoke(manager, "getBreakpointManager");
        for (Object breakpoint : (Iterable<?>) invoke(breakpoints, "getBreakpoints")) {
            Object xBreakpoint = invoke(breakpoint, "getXBreakpoint");
            if (!(xBreakpoint instanceof XLineBreakpoint<?>)) continue;
            if (!fileUrl.equals(((XLineBreakpoint<?>) xBreakpoint).getFileUrl())) continue;
            // 仅重建当前文件在目标进程中的请求，保留用户的条件、命中次数、静音和禁用状态。
            invoke(process.getRequestsManager(), "deleteRequest", breakpoint);
            if (((XBreakpoint<?>) xBreakpoint).isEnabled()) {
                invoke(breakpoint, "createRequest", process);
            }
        }
    }

    private static Object invoke(Object receiver, String name, Object... args) throws ReflectiveOperationException {
        for (Method method : receiver.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
            boolean matches = true;
            for (int index = 0; index < args.length; index++) {
                if (!method.getParameterTypes()[index].isInstance(args[index])) matches = false;
            }
            if (matches) return method.invoke(receiver, args);
        }
        throw new NoSuchMethodException(receiver.getClass().getName() + "." + name);
    }
}
