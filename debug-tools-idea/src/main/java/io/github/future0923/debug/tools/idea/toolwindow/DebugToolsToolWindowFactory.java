package io.github.future0923.debug.tools.idea.toolwindow;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import io.github.future0923.debug.tools.idea.auth.service.IdeaAuthService;
import org.jetbrains.annotations.NotNull;

/**
 * 注册 DebugTools ToolWindow 内容，避免 Kotlin 对新版 ToolWindowFactory 默认方法生成兼容性敏感引用。
 */
public class DebugToolsToolWindowFactory implements ToolWindowFactory, DumbAware {

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        IdeaAuthService.Companion.getInstance().restoreFromTokenAsync(project);
        DebugToolsToolWindowPanel toolWindowPanel = new DebugToolsToolWindowPanel(project);
        DebugToolsToolWindowService.Companion.getInstance(project).bind(toolWindowPanel, toolWindow);
        ContentFactory contentFactory = ApplicationManager.getApplication().getService(ContentFactory.class);
        Content content = contentFactory.createContent(toolWindowPanel, null, false);
        Disposer.register(content, toolWindowPanel);
        toolWindow.getContentManager().addContent(content);
    }
}
