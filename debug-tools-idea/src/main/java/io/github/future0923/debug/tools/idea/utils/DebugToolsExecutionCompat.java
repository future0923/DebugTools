package io.github.future0923.debug.tools.idea.utils;

import com.intellij.execution.Executor;
import com.intellij.execution.ExecutionException;
import com.intellij.execution.RunManager;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.runners.ExecutionEnvironmentBuilder;
import com.intellij.openapi.project.Project;

import java.util.List;

/**
 * 兼容旧 IDE 的执行系统 API 桥，避免 Kotlin 业务代码生成新版 companion 字节码引用。
 */
public final class DebugToolsExecutionCompat {

    /** 老版本也支持的运行实例列表和 executor 查找。 */
    public static java.util.List<com.intellij.execution.ui.RunContentDescriptor> getRunDescriptors(Project project) {
        return com.intellij.execution.ExecutionManager.getInstance(project).getContentManager().getAllDescriptors();
    }

    public static Executor getExecutor(String id) {
        return com.intellij.execution.ExecutorRegistry.getInstance().getExecutorById(id);
    }

    private DebugToolsExecutionCompat() {
    }

    /**
     * 获取当前项目的全部运行配置。
     */
    public static List<RunnerAndConfigurationSettings> getAllRunConfigurationSettings(Project project) {
        return RunManager.getInstance(project).getAllSettings();
    }

    /**
     * 使用指定 executor 和 run profile 创建执行环境。
     */
    public static ExecutionEnvironment buildExecutionEnvironment(
            Project project,
            Executor executor,
            RunProfile runProfile
    ) throws ExecutionException {
        return ExecutionEnvironmentBuilder.create(project, executor, runProfile).build();
    }
}
