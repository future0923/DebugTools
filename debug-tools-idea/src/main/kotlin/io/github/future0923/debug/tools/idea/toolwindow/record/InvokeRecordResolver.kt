package io.github.future0923.debug.tools.idea.toolwindow.record

import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiMethod
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.ui.main.ClassDataContext
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import io.github.future0923.debug.tools.idea.utils.DebugToolsIdeaClassUtil

internal fun resolveRecordMethod(
    project: Project,
    record: InvokeRecordDTO,
    onResolved: (MethodDataContext?) -> Unit,
) {
    ReadAction.nonBlocking<MethodDataContext?> {
        resolveRecordPsiMethod(project, record)?.let { psiMethod ->
            psiMethod.containingClass?.let { psiClass ->
                MethodDataContext(ClassDataContext(psiClass), psiMethod)
            }
        }
    }
        .withDocumentsCommitted(project)
        .finishOnUiThread(ModalityState.any()) { methodDataContext ->
            onResolved(methodDataContext)
        }
        .submit(AppExecutorUtil.getAppExecutorService())
}

private fun resolveRecordPsiMethod(project: Project, record: InvokeRecordDTO): PsiMethod? {
    DebugToolsIdeaClassUtil.findClass(project, record.className)?.let { psiClass ->
        findRecordPsiMethod(psiClass, record)?.let { return it }
    }
    // 历史记录可能来自当前索引外的源码目录，使用持久化的文件位置兜底恢复方法。
    return findRecordPsiMethodBySourcePath(project, record)
}

private fun findRecordPsiMethod(psiClass: PsiClass, record: InvokeRecordDTO): PsiMethod? {
    return psiClass.findMethodsByName(record.methodName, false)
        .firstOrNull { DebugToolsIdeaClassUtil.getMethodDescriptor(it) == record.methodDescriptor }
        ?: DebugToolsIdeaClassUtil.findMethod(psiClass, record.methodName, record.methodSignature)
}

private fun findRecordPsiMethodBySourcePath(project: Project, record: InvokeRecordDTO): PsiMethod? {
    val virtualFile = findRecordSourceFile(record) ?: return null
    val sourceTextOffset = record.sourceTextOffset ?: return null
    val psiFile = PsiManager.getInstance(project).findFile(virtualFile) ?: return null
    val element = psiFile.findElementAt(sourceTextOffset) ?: return null
    val psiMethod = PsiTreeUtil.getParentOfType(element, PsiMethod::class.java, false) ?: return null
    if (psiMethod.name != record.methodName) {
        return null
    }
    return if (DebugToolsIdeaClassUtil.getMethodDescriptor(psiMethod) == record.methodDescriptor ||
        DebugToolsIdeaClassUtil.genMethodSignature(psiMethod) == record.methodSignature
    ) {
        psiMethod
    } else {
        null
    }
}

private fun findRecordSourceFile(record: InvokeRecordDTO): VirtualFile? {
    record.sourceFileUrl?.takeIf { it.isNotBlank() }?.let { sourceFileUrl ->
        VirtualFileManager.getInstance().findFileByUrl(sourceFileUrl)?.let { return it }
    }
    val sourceFilePath = record.sourceFilePath?.takeIf { it.isNotBlank() } ?: return null
    return LocalFileSystem.getInstance().findFileByPath(sourceFilePath)
}
