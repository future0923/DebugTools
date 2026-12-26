package io.github.future0923.debug.tools.idea.debugger;

import com.intellij.debugger.MultiRequestPositionManager;
import com.intellij.debugger.NoDataException;
import com.intellij.debugger.SourcePosition;
import com.intellij.debugger.engine.DebugProcess;
import com.intellij.debugger.requests.ClassPrepareRequestor;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.sun.jdi.AbsentInformationException;
import com.sun.jdi.Location;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.request.ClassPrepareRequest;
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 将 agent 动态编译的脚本、闭包及内部类映射回当前调试会话中的原文件。 */
public final class GroovyDebugPositionManager implements MultiRequestPositionManager {
    private final DebugProcess process;
    // 仅属于该调试会话，不在全局保存 Project；源码历史有界，避免不断编辑脚本积累映射。
    private final Map<String, GroovyDebugSource> sources = new LinkedHashMap<>();
    private final Map<String, String> sourceUrls = new LinkedHashMap<>();

    public GroovyDebugPositionManager(DebugProcess process) {
        this.process = process;
    }

    public synchronized void register(GroovyDebugSource source) {
        sources.put(source.getFileUrl(), source);
        sourceUrls.put(source.getSourceName(), source.getFileUrl());
        while (sourceUrls.size() > 256) {
            sourceUrls.remove(sourceUrls.keySet().iterator().next());
        }
    }

    public synchronized void clear() {
        sources.clear();
        sourceUrls.clear();
    }

    private synchronized GroovyDebugSource source(SourcePosition position) throws NoDataException {
        VirtualFile file = DebugToolsReadAction.INSTANCE.compute(() -> position.getFile().getVirtualFile());
        GroovyDebugSource source = file == null ? null : sources.get(file.getUrl());
        if (source == null) throw NoDataException.INSTANCE;
        return source;
    }

    @Override
    public @Nullable SourcePosition getSourcePosition(@Nullable Location location) throws NoDataException {
        if (location == null) throw NoDataException.INSTANCE;
        final String url;
        final int line;
        try {
            synchronized (this) {
                url = sourceUrls.get(location.sourceName());
            }
            line = location.lineNumber() - 1;
        } catch (AbsentInformationException e) {
            throw NoDataException.INSTANCE;
        }
        if (url == null || line < 0) throw NoDataException.INSTANCE;
        SourcePosition result = DebugToolsReadAction.INSTANCE.compute(() -> {
            VirtualFile file = VirtualFileManager.getInstance().findFileByUrl(url);
            PsiFile psiFile = file == null ? null : PsiManager.getInstance(process.getProject()).findFile(file);
            return psiFile == null ? null : SourcePosition.createFromLine(psiFile, line);
        });
        if (result == null) throw NoDataException.INSTANCE;
        return result;
    }

    @Override
    public @NotNull List<ReferenceType> getAllClasses(@NotNull SourcePosition position) throws NoDataException {
        GroovyDebugSource source = source(position);
        List<ReferenceType> result = new ArrayList<>();
        Set<ReferenceType> visited = new HashSet<>();
        for (String className : source.getClassNames()) {
            for (ReferenceType type : process.getVirtualMachineProxy().classesByName(className)) {
                collect(type, source, result, visited);
            }
        }
        return result;
    }

    /** 同名类可能来自不同执行的 ClassLoader，源码标识用于排除旧版本及应用本身的类。 */
    private void collect(ReferenceType type, GroovyDebugSource source, List<ReferenceType> result, Set<ReferenceType> visited) {
        if (!visited.add(type) || !type.isPrepared() || !matches(type, source)) return;
        result.add(type);
        for (ReferenceType nested : process.getVirtualMachineProxy().nestedTypes(type)) {
            collect(nested, source, result, visited);
        }
    }

    private static boolean matches(ReferenceType type, GroovyDebugSource source) {
        try {
            return source.getSourceName().equals(type.sourceName());
        } catch (AbsentInformationException e) {
            return false;
        }
    }

    @Override
    public @NotNull List<Location> locationsOfLine(@NotNull ReferenceType type, @NotNull SourcePosition position) throws NoDataException {
        GroovyDebugSource source = source(position);
        if (!matches(type, source)) return Collections.emptyList();
        try {
            return type.locationsOfLine(DebugProcess.JAVA_STRATUM, null, position.getLine() + 1);
        } catch (AbsentInformationException e) {
            return Collections.emptyList();
        }
    }

    @Override
    public @NotNull List<ClassPrepareRequest> createPrepareRequests(@NotNull ClassPrepareRequestor requestor,
                                                                   @NotNull SourcePosition position) throws NoDataException {
        GroovyDebugSource source = source(position);
        List<ClassPrepareRequest> result = new ArrayList<>();
        // 类加载事件暂停执行线程，IDEA 装好行断点后再继续，避免脚本第一行抢跑。
        for (String name : source.getClassNames()) {
            result.add(process.getRequestsManager().createClassPrepareRequest(requestor, name));
            result.add(process.getRequestsManager().createClassPrepareRequest(requestor, name + "$*"));
        }
        return result;
    }

    @Override
    public @Nullable ClassPrepareRequest createPrepareRequest(@NotNull ClassPrepareRequestor requestor,
                                                              @NotNull SourcePosition position) throws NoDataException {
        throw NoDataException.INSTANCE; // IDEA 通过 MultiRequestPositionManager 注册脚本及闭包的全部请求。
    }
}
