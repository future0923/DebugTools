package io.github.future0923.debug.tools.idea.search.utils

import com.intellij.openapi.module.Module
import com.intellij.psi.search.GlobalSearchScope
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState

/**
 * 统一管理 URL 结果发现与依赖元数据解析使用的搜索范围。
 */
internal object HttpUrlSearchScope {

    /** 根据用户设置决定是否把依赖库中的 endpoint 纳入搜索结果。 */
    fun resultScope(module: Module): GlobalSearchScope {
        return if (DebugToolsGlobalSettingState.getInstance().searchLibrary) {
            GlobalSearchScope.moduleWithLibrariesScope(module)
        } else {
            GlobalSearchScope.moduleScope(module)
        }
    }

    /** 解析父类型、组合注解和常量时始终允许读取模块依赖及类库。 */
    fun metadataScope(module: Module): GlobalSearchScope {
        return GlobalSearchScope.moduleWithDependenciesAndLibrariesScope(module)
    }
}
