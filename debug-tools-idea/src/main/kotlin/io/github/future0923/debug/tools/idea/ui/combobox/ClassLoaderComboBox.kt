package io.github.future0923.debug.tools.idea.ui.combobox

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import io.github.future0923.debug.tools.base.utils.DebugToolsThreadUtils
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.http.HttpClientUtils
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.swing.DefaultListCellRenderer
import javax.swing.JLabel
import javax.swing.JList

class ClassLoaderComboBox(
    private val project: Project,
    private val connectionId: String,
    width: Int = -1,
    isDefault: Boolean = true,
) : ComboBox<AllClassLoaderRes.Item>(width) {

    companion object {
        private val logger = Logger.getInstance(ClassLoaderComboBox::class.java)

        private val LOADING_ITEM = createPlaceholder("loading", DebugToolsBundle.message("common.loading"))
        private val FAILED_ITEM = createPlaceholder("failed", DebugToolsBundle.message("common.load.fail"))

        private fun createPlaceholder(id: String, name: String): AllClassLoaderRes.Item {
            return AllClassLoaderRes.Item().apply {
                identity = id
                this.name = name
            }
        }

        private fun isPlaceholder(item: AllClassLoaderRes.Item?) =
            item === LOADING_ITEM || item === FAILED_ITEM
    }

    private val refreshVersion = AtomicLong(0)
    private val loading = AtomicBoolean(false)
    private var unselectedPrompt: AllClassLoaderRes.Item? = null

    init {
        renderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: JList<*>,
                value: Any?,
                index: Int,
                isSelected: Boolean,
                cellHasFocus: Boolean,
            ): java.awt.Component {

                val item = value as? AllClassLoaderRes.Item ?: return JLabel()

                val text = compactClassLoaderText(item)
                val tooltip = fullClassLoaderText(item)

                val label = super.getListCellRendererComponent(
                    list, text, index, isSelected, cellHasFocus
                ) as JLabel

                label.text = text
                label.toolTipText = tooltip
                return label
            }
        }

        if (isDefault) {
            addActionListener {
                val selected = selectedItem as? AllClassLoaderRes.Item ?: return@addActionListener

                when {
                    selected === FAILED_ITEM -> refreshClassLoaderLater()
                    !isPlaceholder(selected) && !selected.identity.isNullOrBlank() -> {
                        ProjectState.getInstance(project).setDefaultClassLoader(connectionId, selected)
                    }
                }
            }
        }
    }


    /**
     * 仅刷新，不设置默认
     */
    fun refreshClassLoaderLater() {
        refreshClassLoaderLater(SelectionMode.NONE)
    }

    /**
     * 刷新后使用接口返回的默认 ClassLoader
     */
    fun refreshClassLoaderAndUseRemoteDefault() {
        refreshClassLoaderLater(SelectionMode.REMOTE_DEFAULT)
    }

    /**
     * 刷新后使用指定的 ClassLoader 作为默认
     */
    fun refreshClassLoaderAndUseSpecifiedDefault(item: AllClassLoaderRes.Item?) {
        refreshClassLoaderLater(SelectionMode.SPECIFIED_DEFAULT, item)
    }

    /**
     * 刷新后使用指定 identity 的 ClassLoader 作为默认
     */
    fun refreshClassLoaderAndUseSpecifiedDefault(identity: String?) {
        if (identity.isNullOrBlank()) {
            refreshClassLoaderLater()
            return
        }
        val item = AllClassLoaderRes.Item().apply { this.identity = identity }
        refreshClassLoaderLater(SelectionMode.SPECIFIED_DEFAULT, item)
    }

    /**
     * 设置“未选择”提示项，远端刷新完成后仍保持该提示为当前选择。
     */
    fun showUnselectedPrompt(item: AllClassLoaderRes.Item) {
        unselectedPrompt = item
        removeAllItems()
        addItem(item)
        selectedItem = item
    }

    /* ======================== 核心逻辑 ======================== */

    private fun refreshClassLoaderLater(
        mode: SelectionMode,
        specified: AllClassLoaderRes.Item? = null,
    ) {
        if (!loading.compareAndSet(false, true)) return
        val version = refreshVersion.incrementAndGet()

        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed || version != refreshVersion.get()) {
                loading.set(false)
                return@invokeLater
            }
            showLoading()
        }

        ApplicationManager.getApplication().executeOnPooledThread {
            val result = load()

            if (project.isDisposed || version != refreshVersion.get()) {
                loading.set(false)
                return@executeOnPooledThread
            }

            ApplicationManager.getApplication().invokeLater {
                try {
                    if (project.isDisposed || version != refreshVersion.get()) return@invokeLater

                    if (result == null) {
                        showFailed()
                    } else {
                        apply(result, mode, specified)
                    }
                } finally {
                    loading.set(false)
                }
            }
        }
    }

    private fun load(): RefreshResult? {
        var res: AllClassLoaderRes? = null
        var retry = 0

        while (!Thread.currentThread().isInterrupted && retry < 5) {
            try {
                res = HttpClientUtils.allClassLoader(project, connectionId)
                break
            } catch (e: Exception) {
                retry++
                logger.warn("load classloader failed, retry=$retry", e)
            }

            if (!DebugToolsThreadUtils.sleep(300, TimeUnit.MILLISECONDS)) {
                return null
            }
        }

        val items = res?.itemList?.takeIf { it.isNotEmpty() } ?: return null

        val remoteDefault = items.firstOrNull {
            it?.identity == res.defaultIdentity
        }

        return RefreshResult(items, remoteDefault)
    }

    private fun apply(
        result: RefreshResult,
        mode: SelectionMode,
        specified: AllClassLoaderRes.Item?,
    ) {
        removeAllItems()
        val prompt = unselectedPrompt
        if (prompt != null) {
            addItem(prompt)
        }
        result.items.forEach { addItem(it) }

        val specifiedDefault = findByIdentity(result.items, specified?.identity)
        val target = when (mode) {
            SelectionMode.REMOTE_DEFAULT -> result.remoteDefaultLoader
            SelectionMode.SPECIFIED_DEFAULT ->
                specifiedDefault ?: result.remoteDefaultLoader

            else -> null
        }

        if (target != null) {
            selectedItem = target
            ProjectState.getInstance(project).setDefaultClassLoader(connectionId, target)
            return
        }

        if (prompt != null) {
            selectedItem = prompt
            return
        }

        if (itemCount > 0) selectedIndex = 0
    }

    /* ======================== 选择相关 ======================== */

    fun setSelectedClassLoader(item: AllClassLoaderRes.Item?) {
        val matched = findByIdentityFromCombo(item?.identity) ?: return
        selectedItem = matched
    }

    fun setSelectedClassLoader(identity: String?) {
        val matched = findByIdentityFromCombo(identity) ?: return
        selectedItem = matched
    }

    private fun findByIdentity(
        items: Set<AllClassLoaderRes.Item>?,
        identity: String?,
    ): AllClassLoaderRes.Item? {
        if (identity.isNullOrBlank() || items == null) return null
        return items.firstOrNull { it.identity == identity }
    }

    private fun findByIdentityFromCombo(identity: String?): AllClassLoaderRes.Item? {
        if (identity.isNullOrBlank()) return null
        return (0 until itemCount)
            .mapNotNull { getItemAt(it) }
            .firstOrNull { !isPlaceholder(it) && it.identity == identity }
    }

    /**
     * 下拉框空间有限，只展示类加载器短名和 identity，完整类名放到 tooltip。
     */
    private fun compactClassLoaderText(item: AllClassLoaderRes.Item): String {
        val name = classLoaderName(item)
        if (isPlaceholder(item) || item.identity.isNullOrBlank()) {
            return name
        }
        return "${shortClassLoaderName(name)}@${item.identity}"
    }

    /**
     * tooltip 保留完整类加载器信息，避免短名展示丢失定位能力。
     */
    private fun fullClassLoaderText(item: AllClassLoaderRes.Item): String {
        val name = classLoaderName(item)
        if (isPlaceholder(item) || item.identity.isNullOrBlank()) {
            return name
        }
        return "$name@${item.identity}"
    }

    private fun classLoaderName(item: AllClassLoaderRes.Item): String {
        return item.name.orEmpty()
    }

    private fun shortClassLoaderName(name: String): String {
        return name.substringAfterLast('$').substringAfterLast('.')
    }

    /* ======================== UI ======================== */

    private fun showLoading() {
        if (hasRealItems()) {
            return
        }
        removeAllItems()
        addItem(LOADING_ITEM)
        selectedItem = LOADING_ITEM
    }

    private fun showFailed() {
        if (hasRealItems()) {
            return
        }
        removeAllItems()
        addItem(FAILED_ITEM)
        selectedItem = FAILED_ITEM
    }

    private fun hasRealItems(): Boolean {
        return (0 until itemCount)
            .mapNotNull { getItemAt(it) }
            .any { !isPlaceholder(it) }
    }

    /* ======================== 内部结构 ======================== */

    private enum class SelectionMode {
        NONE,
        REMOTE_DEFAULT,
        SPECIFIED_DEFAULT
    }

    private data class RefreshResult(
        val items: Set<AllClassLoaderRes.Item>,
        val remoteDefaultLoader: AllClassLoaderRes.Item?,
    )
}
