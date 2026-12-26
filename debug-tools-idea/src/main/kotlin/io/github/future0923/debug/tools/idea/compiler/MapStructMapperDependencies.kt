package io.github.future0923.debug.tools.idea.compiler

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.searches.ClassInheritorsSearch
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.util.PsiTreeUtil
import java.util.ArrayDeque

/** 在后台 smart read action 中查找需要随 Java 类型一起重新生成的 Mapper。 */
internal object MapStructMapperDependencies {
    private const val MAPPER = "org.mapstruct.Mapper"

    @JvmStatic
    fun findMapperFiles(project: Project, files: Collection<VirtualFile>): Set<VirtualFile> {
        val scope = GlobalSearchScope.projectScope(project)
        if (JavaPsiFacade.getInstance(project).findClass(MAPPER, GlobalSearchScope.allScope(project)) == null) {
            return emptySet()
        }
        val manager = PsiManager.getInstance(project)
        val fileIndex = ProjectFileIndex.getInstance(project)
        val pending = ArrayDeque<PsiClass>()
        val visited = HashSet<PsiClass>()
        val result = LinkedHashSet<VirtualFile>()

        fun enqueue(type: PsiClass) {
            if (visited.add(type)) pending.add(type)
        }

        fun enqueueDeclaredTypes(type: PsiClass) {
            enqueue(type)
            type.innerClasses.forEach(::enqueueDeclaredTypes)
        }

        files.forEach { file ->
            (manager.findFile(file) as? PsiJavaFile)?.classes?.forEach(::enqueueDeclaredTypes)
        }
        while (pending.isNotEmpty()) {
            ProgressManager.checkCanceled()
            val changedType = pending.removeFirst()
            // 基类字段变化也可能改变映射；把项目中的派生类型纳入反向查找。
            ClassInheritorsSearch.search(changedType, scope, false).forEach { inheritor ->
                enqueue(inheritor)
                true
            }
            ReferencesSearch.search(changedType, scope).forEach { reference ->
                ProgressManager.checkCanceled()
                var owner = PsiTreeUtil.getParentOfType(reference.element, PsiClass::class.java, false)
                while (owner != null) {
                    if (owner.modifierList?.findAnnotation(MAPPER) != null) {
                        val mapperFile = owner.containingFile?.virtualFile
                        if (mapperFile != null && mapperFile.extension == "java" && fileIndex.isInSource(mapperFile)) {
                            result.add(mapperFile)
                            // uses/config 或继承关系可能让其他 Mapper 依赖当前 Mapper。
                            enqueue(owner)
                        }
                        break
                    }
                    owner = owner.containingClass
                }
                true
            }
        }
        return result
    }
}
