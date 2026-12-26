package io.github.future0923.debug.tools.idea.ui.combobox

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes

/**
 * 校验 ClassLoader 下拉框在缓存默认值失效时仍优先使用远端默认项。
 */
class ClassLoaderComboBoxTest : BasePlatformTestCase() {

    fun testSpecifiedDefaultFallsBackToRemoteDefaultWhenCachedIdentityIsMissing() {
        val comboBox = ClassLoaderComboBox(project, "test-connection")
        val appClassLoader = classLoaderItem("sun.misc.Launcher\$AppClassLoader", "18b4aac2")
        val extClassLoader = classLoaderItem("sun.misc.Launcher\$ExtClassLoader", "11758f2a")
        val staleCachedLoader = classLoaderItem("sun.misc.Launcher\$AppClassLoader", "stale")

        applyRefreshResult(
            comboBox = comboBox,
            items = linkedSetOf(extClassLoader, appClassLoader),
            remoteDefaultLoader = appClassLoader,
            specifiedLoader = staleCachedLoader,
        )

        assertSame(appClassLoader, comboBox.selectedItem)
    }

    fun testRefreshFailureKeepsExistingClassLoaderSelection() {
        val comboBox = ClassLoaderComboBox(project, "test-connection")
        val existingLoader = classLoaderItem("sun.misc.Launcher\$AppClassLoader", "18b4aac2")
        comboBox.addItem(existingLoader)
        comboBox.selectedItem = existingLoader

        showFailed(comboBox)

        assertSame(existingLoader, comboBox.selectedItem)
        assertEquals(1, comboBox.itemCount)
    }

    /**
     * 测试数据只关心接口里的类加载器名称和 identity。
     */
    private fun classLoaderItem(name: String, identity: String): AllClassLoaderRes.Item {
        return AllClassLoaderRes.Item().apply {
            this.name = name
            this.identity = identity
        }
    }

    /**
     * 通过私有刷新结果入口验证选择策略，避免为了测试扩大生产 API 可见性。
     */
    private fun applyRefreshResult(
        comboBox: ClassLoaderComboBox,
        items: Set<AllClassLoaderRes.Item>,
        remoteDefaultLoader: AllClassLoaderRes.Item,
        specifiedLoader: AllClassLoaderRes.Item,
    ) {
        val refreshResultClass = ClassLoaderComboBox::class.java.declaredClasses
            .first { it.simpleName == "RefreshResult" }
        val selectionModeClass = ClassLoaderComboBox::class.java.declaredClasses
            .first { it.simpleName == "SelectionMode" }
        val refreshResult = refreshResultClass.declaredConstructors.first().apply {
            isAccessible = true
        }.newInstance(items, remoteDefaultLoader)
        val specifiedDefault = selectionModeClass.enumConstants
            .first { (it as Enum<*>).name == "SPECIFIED_DEFAULT" }
        val applyMethod = ClassLoaderComboBox::class.java.getDeclaredMethod(
            "apply",
            refreshResultClass,
            selectionModeClass,
            AllClassLoaderRes.Item::class.java,
        ).apply {
            isAccessible = true
        }

        applyMethod.invoke(comboBox, refreshResult, specifiedDefault, specifiedLoader)
    }

    private fun showFailed(comboBox: ClassLoaderComboBox) {
        val showFailedMethod = ClassLoaderComboBox::class.java.getDeclaredMethod("showFailed").apply {
            isAccessible = true
        }
        showFailedMethod.invoke(comboBox)
    }
}
