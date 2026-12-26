package io.github.future0923.debug.tools.idea.compiler;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.task.ModuleFilesBuildTask;
import com.intellij.task.ProjectTask;
import com.intellij.task.ProjectTaskContext;
import com.intellij.task.ProjectTaskRunner;
import com.intellij.util.concurrency.AppExecutorUtil;
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.concurrency.AsyncPromise;
import org.jetbrains.concurrency.CancellablePromise;
import org.jetbrains.concurrency.Promise;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** 补齐 MapStruct 源码依赖，再交还原生执行器，保留同一次编译的 HotSwap 上下文。 */
public final class MapStructProjectTaskRunner extends ProjectTaskRunner {
    private static final Logger LOG = Logger.getInstance(MapStructProjectTaskRunner.class);
    private final Supplier<List<ProjectTaskRunner>> runners;

    public MapStructProjectTaskRunner() {
        this(() -> ProjectTaskRunner.EP_NAME.getExtensionList());
    }

    /** 测试可替换委托执行器列表，不需要启动真实编译进程。 */
    MapStructProjectTaskRunner(Supplier<List<ProjectTaskRunner>> runners) {
        this.runners = runners;
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean canRun(@NotNull ProjectTask task) {
        return task instanceof ModuleFilesBuildTask
                && Arrays.stream(((ModuleFilesBuildTask) task).getFiles())
                .anyMatch(file -> "java".equalsIgnoreCase(file.getExtension()));
    }

    @Override
    public boolean canRun(@NotNull Project project, @NotNull ProjectTask task, @Nullable ProjectTaskContext context) {
        return canRun(task);
    }

    @Override
    public @NotNull Promise<Result> run(@NotNull Project project, @NotNull ProjectTaskContext context,
                                        ProjectTask @NotNull ... tasks) {
        AsyncPromise<Result> promise = new AsyncPromise<>();
        // 智能模式等待、PSI resolve 和索引查询均由可取消的后台读操作管理。
        CancellablePromise<ProjectTask[]> analysis = ReadAction.nonBlocking(() -> expandTasks(project, tasks))
                .inSmartMode(project)
                .expireWith(project)
                .submit(AppExecutorUtil.getAppExecutorService());
        analysis.onSuccess(expanded -> {
            try {
                ProjectTaskRunner delegate = findDelegate(project, context, tasks);
                delegate.run(project, context, expanded)
                        .onSuccess(promise::setResult)
                        .onError(promise::setError);
            } catch (Exception error) {
                LOG.warn("MapStruct compilation task failed", error);
                promise.setError(error);
            }
        }).onError(promise::setError);
        // 项目释放或调用方取消时，让外层原生任务也结束，避免一直等待编译回调。
        analysis.onProcessed(ignored -> {
            if (analysis.isCancelled()) promise.cancel();
        });
        promise.onProcessed(ignored -> {
            if (promise.isCancelled()) analysis.cancel();
        });
        return promise;
    }

    /** 按扩展点顺序委托后续执行器，既不重入任务管理器，也不引用 JPS 内部类。 */
    private ProjectTaskRunner findDelegate(Project project, ProjectTaskContext context, ProjectTask[] tasks) {
        boolean afterSelf = false;
        for (ProjectTaskRunner runner : runners.get()) {
            if (runner == this) {
                afterSelf = true;
            } else if (afterSelf && Arrays.stream(tasks).allMatch(task -> runner.canRun(project, task, context))) {
                return runner;
            }
        }
        throw new IllegalStateException(DebugToolsBundle.Companion.message("error.mapstruct.compiler.runner.missing"));
    }

    /** 在读访问中按模块合并文件，跨模块 Mapper 的编译产物仍由 IDEA 正常上报。 */
    static ProjectTask[] expandTasks(Project project, ProjectTask[] tasks) {
        Map<Module, Set<VirtualFile>> filesByModule = new LinkedHashMap<>();
        Map<Module, ModuleFilesBuildTask> originals = new LinkedHashMap<>();
        Set<VirtualFile> inputFiles = new LinkedHashSet<>();
        for (ProjectTask task : tasks) {
            ModuleFilesBuildTask fileTask = (ModuleFilesBuildTask) task;
            originals.putIfAbsent(fileTask.getModule(), fileTask);
            filesByModule.computeIfAbsent(fileTask.getModule(), ignored -> new LinkedHashSet<>())
                    .addAll(Arrays.asList(fileTask.getFiles()));
            inputFiles.addAll(Arrays.asList(fileTask.getFiles()));
        }
        Set<VirtualFile> mapperFiles = MapStructMapperDependencies.findMapperFiles(project, inputFiles);
        if (inputFiles.containsAll(mapperFiles)) return tasks;
        ProjectFileIndex index = ProjectFileIndex.getInstance(project);
        List<String> addedPaths = new ArrayList<>();
        for (VirtualFile file : mapperFiles) {
            Module module = index.getModuleForFile(file);
            if (module != null && filesByModule.computeIfAbsent(module, ignored -> new LinkedHashSet<>()).add(file)) {
                addedPaths.add(file.getPath());
            }
        }
        if (addedPaths.isEmpty()) return tasks;
        LOG.info("MapStruct compilation dependencies added: " + addedPaths);
        ModuleFilesBuildTask prototype = originals.values().iterator().next();
        List<ProjectTask> expanded = new ArrayList<>();
        filesByModule.forEach((module, files) -> expanded.add(new MapperFilesBuildTask(
                originals.getOrDefault(module, prototype), module, files)));
        return expanded.toArray(new ProjectTask[0]);
    }

    /** 仅扩展文件与所属模块，其他任务语义沿用 IDEA 原始文件任务。 */
    private static final class MapperFilesBuildTask implements ModuleFilesBuildTask {
        private final ModuleFilesBuildTask original;
        private final Module module;
        private final VirtualFile[] files;

        private MapperFilesBuildTask(ModuleFilesBuildTask original, Module module, Collection<VirtualFile> files) {
            this.original = original;
            this.module = module;
            this.files = files.toArray(new VirtualFile[0]);
        }

        @Override public VirtualFile[] getFiles() { return files.clone(); }
        @Override public @NotNull Module getModule() { return module; }
        @Override public boolean isIncrementalBuild() { return original.isIncrementalBuild(); }
        @Override public boolean isIncludeDependentModules() { return original.isIncludeDependentModules(); }
        @Override public boolean isIncludeRuntimeDependencies() { return original.isIncludeRuntimeDependencies(); }
        @Override public @NotNull String getPresentableName() { return original.getPresentableName(); }
    }
}
