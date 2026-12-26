package io.github.future0923.debug.tools.idea.k8s.ui

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.k8s.model.K8sContext
import io.github.future0923.debug.tools.idea.k8s.model.K8sTargetItem
import io.github.future0923.debug.tools.idea.k8s.model.K8sTargetType
import io.github.future0923.debug.tools.idea.k8s.service.K8sAgentInjector
import io.github.future0923.debug.tools.idea.k8s.service.K8sCliService
import io.github.future0923.debug.tools.idea.k8s.service.K8sPodPortDetector
import io.github.future0923.debug.tools.idea.k8s.service.K8sPortForwardManager
import io.github.future0923.debug.tools.idea.k8s.utils.K8sPortUtils
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.LanguageSetting
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.concurrent.CompletableFuture
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.event.DocumentEvent

class K8sTargetDialog(private val project: Project) : DialogWrapper(project, true) {

    companion object {
        private val LOG = Logger.getInstance(K8sTargetDialog::class.java)
    }

    private val contextComboBox = ComboBox<K8sContext>()
    private val namespaceComboBox = ComboBox<String>()
    private val containerComboBox = ComboBox<String>()

    private val podsCheckBox = JBCheckBox(DebugToolsBundle.message("dialog.k8s.checkbox.pods"), true)
    private val deploymentsCheckBox = JBCheckBox(DebugToolsBundle.message("dialog.k8s.checkbox.deployments"), true)

    private val searchField = JBTextField().apply {
        emptyText.text = DebugToolsBundle.message("dialog.k8s.filter.placeholder")
    }
    private val listModel = K8sTargetListModel()
    private val targetList = JBList(listModel)

    private val tcpPortField = JBTextField("12345", 8)
    private val httpPortField = JBTextField("22222", 8)
    private val autoPortCheckBox = JBCheckBox(DebugToolsBundle.message("dialog.k8s.advanced.auto.port"), true)
    private val portHintLabel = JBLabel("").apply {
        foreground = com.intellij.ui.JBColor.GRAY
        font = font.deriveFont(font.size2D - 1f)
    }

    private var isUpdatingUI = false
    private var isPortManuallyEdited = false
    private var probeRequestId = 0L

    init {
        title = DebugToolsBundle.message("dialog.k8s.title")
        setOKButtonText(DebugToolsBundle.message("dialog.k8s.btn.connect"))
        setCancelButtonText(DebugToolsBundle.message("dialog.k8s.btn.cancel"))
        targetList.emptyText.text = DebugToolsBundle.message("dialog.k8s.loading")
        init()
        loadClusterDataAsync()
    }

    override fun createCenterPanel(): JComponent {
        val mainPanel = JPanel(BorderLayout(0, JBUI.scale(12)))
        mainPanel.preferredSize = Dimension(JBUI.scale(480), JBUI.scale(560))

        // Top context & namespace selectors
        val topPanel = JPanel(GridBagLayout())
        val gbc = GridBagConstraints()
        gbc.fill = GridBagConstraints.HORIZONTAL
        gbc.insets = JBUI.insets(4, 0)

        gbc.gridx = 0
        gbc.gridy = 0
        gbc.weightx = 0.35
        topPanel.add(JBLabel(DebugToolsBundle.message("dialog.k8s.context")), gbc)

        gbc.gridx = 1
        gbc.gridy = 0
        gbc.weightx = 0.65
        contextComboBox.renderer = object : SimpleListCellRenderer<K8sContext>() {
            override fun customize(list: JList<out K8sContext>, value: K8sContext?, index: Int, selected: Boolean, hasFocus: Boolean) {
                if (value != null) {
                    text = value.name + if (value.isCurrent) " (current)" else ""
                }
            }
        }
        topPanel.add(contextComboBox, gbc)

        gbc.gridx = 0
        gbc.gridy = 1
        gbc.weightx = 0.35
        topPanel.add(JBLabel(DebugToolsBundle.message("dialog.k8s.namespace")), gbc)

        gbc.gridx = 1
        gbc.gridy = 1
        gbc.weightx = 0.65
        topPanel.add(namespaceComboBox, gbc)

        mainPanel.add(topPanel, BorderLayout.NORTH)

        // Center target selector
        val centerPanel = JPanel(BorderLayout(0, JBUI.scale(8)))

        val targetHeader = JPanel(BorderLayout())
        val selectTargetTitle = JBLabel(DebugToolsBundle.message("dialog.k8s.target"))
        selectTargetTitle.font = selectTargetTitle.font.deriveFont(Font.BOLD)
        targetHeader.add(selectTargetTitle, BorderLayout.NORTH)

        val checkBoxesPanel = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(10), 0))
        checkBoxesPanel.add(podsCheckBox)
        checkBoxesPanel.add(deploymentsCheckBox)
        targetHeader.add(checkBoxesPanel, BorderLayout.SOUTH)

        centerPanel.add(targetHeader, BorderLayout.NORTH)

        // Filter and list
        val listContainer = JPanel(BorderLayout(0, JBUI.scale(6))).apply {
            isOpaque = false
        }
        listContainer.add(searchField, BorderLayout.NORTH)

        targetList.cellRenderer = K8sTargetListCellRenderer()
        targetList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        targetList.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                val index = targetList.locationToIndex(e.point)
                if (index >= 0 && targetList.getCellBounds(index, index)?.contains(e.point) == true) {
                    if (targetList.selectedIndex != index) {
                        targetList.selectedIndex = index
                    }
                }
            }

            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) {
                    val index = targetList.locationToIndex(e.point)
                    if (index >= 0 && targetList.getCellBounds(index, index)?.contains(e.point) == true) {
                        targetList.selectedIndex = index
                        updateContainerComboBox()
                        updatePortFieldsBasedOnTarget()
                    }
                    if (targetList.selectedValue != null) {
                        doOKAction()
                    }
                }
            }
        })
        targetList.addListSelectionListener { e ->
            if (!e.valueIsAdjusting) {
                isPortManuallyEdited = false
                updateContainerComboBox()
                updatePortFieldsBasedOnTarget()
            }
        }

        val scrollPane = JBScrollPane(targetList)
        scrollPane.preferredSize = Dimension(JBUI.scale(460), JBUI.scale(230))
        listContainer.add(scrollPane, BorderLayout.CENTER)

        centerPanel.add(listContainer, BorderLayout.CENTER)

        // Advanced port and container options
        val advancedPanel = JPanel(GridBagLayout())
        val advGbc = GridBagConstraints()
        advGbc.fill = GridBagConstraints.HORIZONTAL
        advGbc.insets = JBUI.insets(3, 0)

        // Container selector
        advGbc.gridx = 0
        advGbc.gridy = 0
        advGbc.weightx = 0.35
        advancedPanel.add(JBLabel(DebugToolsBundle.message("dialog.k8s.container")), advGbc)

        advGbc.gridx = 1
        advGbc.gridy = 0
        advGbc.weightx = 0.65
        advancedPanel.add(containerComboBox, advGbc)

        // Local TCP Port
        advGbc.gridx = 0
        advGbc.gridy = 1
        advGbc.weightx = 0.35
        advancedPanel.add(JBLabel(DebugToolsBundle.message("dialog.k8s.advanced.local.port")), advGbc)

        advGbc.gridx = 1
        advGbc.gridy = 1
        advGbc.weightx = 0.65
        val portRow = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0))
        portRow.add(tcpPortField)
        portRow.add(JBLabel("  " + DebugToolsBundle.message("dialog.k8s.advanced.local.http") + " "))
        portRow.add(httpPortField)
        advancedPanel.add(portRow, advGbc)

        // Port hint row
        advGbc.gridx = 1
        advGbc.gridy = 2
        advGbc.weightx = 0.65
        advancedPanel.add(portHintLabel, advGbc)

        // Auto allocate
        advGbc.gridx = 1
        advGbc.gridy = 3
        advGbc.weightx = 0.65
        advancedPanel.add(autoPortCheckBox, advGbc)

        centerPanel.add(advancedPanel, BorderLayout.SOUTH)

        mainPanel.add(centerPanel, BorderLayout.CENTER)

        initListeners()
        return mainPanel
    }

    private fun initListeners() {
        searchField.document.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) {
                val previousSelected = targetList.selectedValue
                listModel.filterText = searchField.text
                syncSelectionAfterModelFilterChange(previousSelected)
            }
        })

        podsCheckBox.addActionListener {
            val previousSelected = targetList.selectedValue
            listModel.isShowPods = podsCheckBox.isSelected
            syncSelectionAfterModelFilterChange(previousSelected)
        }
        deploymentsCheckBox.addActionListener {
            val previousSelected = targetList.selectedValue
            listModel.isShowDeployments = deploymentsCheckBox.isSelected
            syncSelectionAfterModelFilterChange(previousSelected)
        }

        contextComboBox.addActionListener {
            if (isUpdatingUI) return@addActionListener
            val selected = contextComboBox.selectedItem as? K8sContext
            if (selected != null) {
                loadNamespacesAsync(selected.name)
            }
        }

        namespaceComboBox.addActionListener {
            if (isUpdatingUI) return@addActionListener
            val selectedNs = namespaceComboBox.selectedItem as? String
            if (selectedNs != null) {
                val selectedCtx = contextComboBox.selectedItem as? K8sContext
                loadTargetsAsync(selectedCtx?.name, selectedNs)
            }
        }

        containerComboBox.addActionListener {
            if (!isUpdatingUI) {
                updatePortFieldsBasedOnTarget()
            }
        }

        val portDocListener = object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) {
                if (!isUpdatingUI) {
                    isPortManuallyEdited = true
                    portHintLabel.text = ""
                }
            }
        }
        tcpPortField.document.addDocumentListener(portDocListener)
        httpPortField.document.addDocumentListener(portDocListener)
    }

    private fun syncSelectionAfterModelFilterChange(previousSelected: K8sTargetItem?) {
        val newIndex = if (previousSelected != null) listModel.indexOf(previousSelected) else -1
        if (newIndex >= 0) {
            if (targetList.selectedIndex != newIndex) {
                targetList.selectedIndex = newIndex
            }
        } else if (listModel.size > 0) {
            targetList.selectedIndex = 0
        } else {
            targetList.clearSelection()
            containerComboBox.removeAllItems()
        }
        updateContainerComboBox()
        updatePortFieldsBasedOnTarget()
    }

    private fun updatePortFieldsBasedOnTarget() {
        if (isPortManuallyEdited) return
        val item = targetList.selectedValue ?: return
        val container = item.resolveValidContainer(containerComboBox.selectedItem as? String)
        val businessPort = item.getPrimaryBusinessPort(container)
        val selectedCtx = contextComboBox.selectedItem as? K8sContext
        val reservedPorts = K8sPortForwardManager.getInstance(project).getReservedPortsForOtherTargets(
            targetName = item.displayName,
            podName = if (item.type == K8sTargetType.POD) item.name else null,
            namespace = item.namespace,
            context = selectedCtx?.name
        )
        isUpdatingUI = true
        try {
            if (businessPort != null && businessPort > 0) {
                val baseHttp = businessPort + 10000
                val baseTcp = businessPort + 20000
                val derivedTcp = if (autoPortCheckBox.isSelected) {
                    K8sPortUtils.findAvailablePort(baseTcp, excludedPorts = reservedPorts)
                } else {
                    baseTcp
                }
                val derivedHttp = if (autoPortCheckBox.isSelected) {
                    K8sPortUtils.findAvailablePort(
                        if (baseHttp == derivedTcp) derivedTcp + 1 else baseHttp,
                        excludedPorts = reservedPorts + derivedTcp
                    )
                } else {
                    baseHttp
                }
                tcpPortField.text = derivedTcp.toString()
                httpPortField.text = derivedHttp.toString()
                portHintLabel.text = DebugToolsBundle.message("dialog.k8s.advanced.port.derived", businessPort)
            } else {
                val derivedTcp = if (autoPortCheckBox.isSelected) {
                    K8sPortUtils.findAvailablePort(12345, excludedPorts = reservedPorts)
                } else {
                    12345
                }
                val derivedHttp = if (autoPortCheckBox.isSelected) {
                    K8sPortUtils.findAvailablePort(22222, excludedPorts = reservedPorts + derivedTcp)
                } else {
                    22222
                }
                tcpPortField.text = derivedTcp.toString()
                httpPortField.text = derivedHttp.toString()
                portHintLabel.text = ""
            }
        } finally {
            isUpdatingUI = false
        }
        triggerProbeAsync(item, container)
    }

    private fun triggerProbeAsync(item: K8sTargetItem, container: String?) {
        if (isPortManuallyEdited) return
        val currentRequestId = ++probeRequestId
        val selectedCtx = contextComboBox.selectedItem as? K8sContext
        val context = selectedCtx?.name
        val namespace = (namespaceComboBox.selectedItem as? String)?.takeIf { it.isNotEmpty() } ?: "default"

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                var targetPod = item.name
                var validContainer = item.resolveValidContainer(container)
                if (item.type == K8sTargetType.DEPLOYMENT) {
                    val resolvedPodItem = K8sCliService.instance.resolvePodItemForDeployment(context, namespace, item.name)
                    if (resolvedPodItem != null) {
                        targetPod = resolvedPodItem.name
                        validContainer = resolvedPodItem.resolveValidContainer(validContainer)
                    } else {
                        return@executeOnPooledThread
                    }
                }

                val probe = K8sPodPortDetector.instance.detectPorts(
                    context = context,
                    namespace = namespace,
                    pod = targetPod,
                    container = validContainer,
                    timeoutMs = 6000
                )

                ApplicationManager.getApplication().invokeLater({
                    if (probeRequestId != currentRequestId || isPortManuallyEdited) return@invokeLater
                    if (probe.isAgentRunning && probe.tcpPort != null && probe.httpPort != null) {
                        if (!item.hasDebugTools) {
                            item.hasDebugTools = true
                            targetList.repaint()
                        }
                        val reserved = K8sPortForwardManager.getInstance(project).getReservedPortsForOtherTargets(
                            targetName = item.displayName,
                            podName = targetPod,
                            namespace = namespace,
                            context = context
                        )
                        val suggestedTcp = if (autoPortCheckBox.isSelected) {
                            K8sPortUtils.findAvailablePort(probe.tcpPort, excludedPorts = reserved)
                        } else {
                            probe.tcpPort
                        }
                        val suggestedHttp = if (autoPortCheckBox.isSelected) {
                            K8sPortUtils.findAvailablePort(
                                if (probe.httpPort == suggestedTcp) suggestedTcp + 1 else probe.httpPort,
                                excludedPorts = reserved + suggestedTcp
                            )
                        } else {
                            probe.httpPort
                        }
                        isUpdatingUI = true
                        try {
                            tcpPortField.text = suggestedTcp.toString()
                            httpPortField.text = suggestedHttp.toString()
                            val isZh = DebugToolsGlobalSettingState.getInstance().language == LanguageSetting.CHINESE
                            portHintLabel.text = if (isZh) {
                                "（已探测到 Pod 运行中 Agent 端口 TCP:${probe.tcpPort}, HTTP:${probe.httpPort}）"
                            } else {
                                "(Detected running Agent ports TCP:${probe.tcpPort}, HTTP:${probe.httpPort})"
                            }
                        } finally {
                            isUpdatingUI = false
                        }
                    }
                }, ModalityState.any())
            } catch (e: Exception) {
                LOG.debug("Target probe failed: ${e.message}")
            }
        }
    }

    private fun updateContainerComboBox() {
        isUpdatingUI = true
        try {
            containerComboBox.removeAllItems()
            val item = targetList.selectedValue
            if (item != null && item.containers.isNotEmpty()) {
                for (c in item.containers) {
                    if (!"istio-proxy".equals(c, ignoreCase = true) && !"linkerd-proxy".equals(c, ignoreCase = true)) {
                        containerComboBox.addItem(c)
                    }
                }
                if (containerComboBox.itemCount == 0) {
                    for (c in item.containers) {
                        containerComboBox.addItem(c)
                    }
                }
                if (containerComboBox.itemCount > 0) {
                    containerComboBox.selectedIndex = 0
                }
            }
        } finally {
            isUpdatingUI = false
        }
    }

    private fun loadClusterDataAsync() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val cli = K8sCliService.instance
            val contexts = cli.getContexts()
            val activeCtx = contexts.firstOrNull { it.isCurrent } ?: contexts.firstOrNull()
            val activeCtxName = activeCtx?.name
            val namespaces = cli.getNamespaces(activeCtxName)

            ApplicationManager.getApplication().invokeLater({
                isUpdatingUI = true
                try {
                    contextComboBox.removeAllItems()
                    for (ctx in contexts) {
                        contextComboBox.addItem(ctx)
                    }
                    if (activeCtx != null) {
                        contextComboBox.selectedItem = activeCtx
                    }

                    namespaceComboBox.removeAllItems()
                    for (ns in namespaces) {
                        namespaceComboBox.addItem(ns)
                    }
                    if (namespaces.contains("default")) {
                        namespaceComboBox.selectedItem = "default"
                    } else if (namespaces.isNotEmpty()) {
                        namespaceComboBox.selectedIndex = 0
                    }
                } finally {
                    isUpdatingUI = false
                }

                val defaultNs = (namespaceComboBox.selectedItem as? String) ?: "default"
                loadTargetsAsync(activeCtxName, defaultNs)
            }, ModalityState.any())
        }
    }

    private fun loadNamespacesAsync(context: String?) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val namespaces = K8sCliService.instance.getNamespaces(context)
            ApplicationManager.getApplication().invokeLater({
                isUpdatingUI = true
                try {
                    namespaceComboBox.removeAllItems()
                    for (ns in namespaces) {
                        namespaceComboBox.addItem(ns)
                    }
                    if (namespaces.contains("default")) {
                        namespaceComboBox.selectedItem = "default"
                    } else if (namespaces.isNotEmpty()) {
                        namespaceComboBox.selectedIndex = 0
                    }
                } finally {
                    isUpdatingUI = false
                }
                val currentNs = namespaceComboBox.selectedItem as? String
                if (currentNs != null) {
                    loadTargetsAsync(context, currentNs)
                }
            }, ModalityState.any())
        }
    }

    private fun loadTargetsAsync(context: String?, namespace: String) {
        targetList.emptyText.text = DebugToolsBundle.message("dialog.k8s.loading")
        ApplicationManager.getApplication().executeOnPooledThread {
            val cli = K8sCliService.instance
            val executor = AppExecutorUtil.getAppExecutorService()

            val deploymentsFuture = CompletableFuture.supplyAsync({ cli.getDeployments(context, namespace) }, executor)
            val podsFuture = CompletableFuture.supplyAsync({ cli.getPods(context, namespace) }, executor)
            val servicePortsFuture = CompletableFuture.supplyAsync({ cli.getServicePorts(context, namespace) }, executor)

            val deployments = deploymentsFuture.join()
            val pods = podsFuture.join()
            val servicePorts = servicePortsFuture.join()

            if (servicePorts.isNotEmpty()) {
                for (item in deployments) {
                    item.servicePort = servicePorts[item.name]
                }
                for (item in pods) {
                    val matchedSvc = servicePorts.entries.firstOrNull { (sName, _) -> item.name.startsWith("$sName-") }
                    item.servicePort = matchedSvc?.value
                }
            }

            for (dep in deployments) {
                if (!dep.hasDebugTools) {
                    dep.hasDebugTools = pods.any { it.name.startsWith("${dep.name}-") && it.hasDebugTools }
                }
            }

            val targets = mutableListOf<K8sTargetItem>()
            targets.addAll(deployments)
            targets.addAll(pods)

            ApplicationManager.getApplication().invokeLater({
                isPortManuallyEdited = false
                listModel.setItems(targets)
                if (listModel.size > 0) {
                    targetList.selectedIndex = 0
                    updateContainerComboBox()
                    updatePortFieldsBasedOnTarget()
                } else {
                    targetList.emptyText.text = DebugToolsBundle.message("dialog.k8s.no.targets")
                }
            }, ModalityState.any())
        }
    }

    override fun doOKAction() {
        val selected = targetList.selectedValue
        if (selected == null) {
            Messages.showWarningDialog(project, "Please select a target Pod or Deployment to debug.", "No Target Selected")
            return
        }

        val selectedCtx = contextComboBox.selectedItem as? K8sContext
        val finalContext = selectedCtx?.name

        val namespace = (namespaceComboBox.selectedItem as? String)?.takeIf { it.isNotEmpty() } ?: "default"
        val selectedContainer = selected.resolveValidContainer(containerComboBox.selectedItem as? String)

        var baseTcpPort = 12345
        var baseHttpPort = 22222
        try {
            baseTcpPort = tcpPortField.text.trim().toInt()
            baseHttpPort = httpPortField.text.trim().toInt()
        } catch (ignored: NumberFormatException) {
        }

        val autoPort = autoPortCheckBox.isSelected
        val userInputTcp = baseTcpPort
        val userInputHttp = baseHttpPort

        val finalNamespace = namespace
        val finalContainer = selectedContainer
        val finalTarget = selected

        super.doOKAction()

        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Connecting to K8s: ${selected.displayName}", true) {
            override fun run(indicator: ProgressIndicator) {
                try {
                    indicator.isIndeterminate = false
                    indicator.text = "Resolving target Pod..."
                    indicator.fraction = 0.1

                    var targetPod = finalTarget.name
                    var targetContainer = finalTarget.resolveValidContainer(finalContainer)
                    if (finalTarget.type == K8sTargetType.DEPLOYMENT) {
                        indicator.text = "Finding running Pod for deployment ${finalTarget.name}..."
                        val resolvedPodItem = K8sCliService.instance.resolvePodItemForDeployment(finalContext, finalNamespace, finalTarget.name)
                            ?: throw RuntimeException("No running Pod found for deployment: ${finalTarget.name}")
                        targetPod = resolvedPodItem.name
                        targetContainer = resolvedPodItem.resolveValidContainer(targetContainer)
                    } else if (finalTarget.containers.isEmpty()) {
                        val podItem = K8sCliService.instance.getPods(finalContext, finalNamespace).firstOrNull { it.name == targetPod }
                        if (podItem != null) {
                            targetContainer = podItem.resolveValidContainer(targetContainer)
                        }
                    }

                    // Step 1: Probe Pod runtime debug status to determine Remote Ports
                    indicator.text = "Probing target Pod debug status..."
                    indicator.fraction = 0.2

                    val probeResult = K8sPodPortDetector.instance.detectPorts(
                        context = finalContext,
                        namespace = finalNamespace,
                        pod = targetPod,
                        container = targetContainer
                    )

                    var actualRemoteTcp: Int
                    var actualRemoteHttp: Int

                    if (probeResult.isAgentRunning && probeResult.tcpPort != null && probeResult.httpPort != null) {
                        // Branch A: Pod already loaded agent!
                        actualRemoteTcp = probeResult.tcpPort
                        actualRemoteHttp = probeResult.httpPort
                        LOG.info("Branch A: Pod $targetPod already running DebugTools agent on TCP=$actualRemoteTcp, HTTP=$actualRemoteHttp. Skipping injection.")
                        indicator.text = "Agent detected running on TCP: $actualRemoteTcp, HTTP: $actualRemoteHttp. Skipping injection..."
                        indicator.fraction = 0.7
                    } else {
                        // Branch B: Native Pod (not loaded)
                        val bizPort = probeResult.bizPort ?: finalTarget.getPrimaryBusinessPort(targetContainer)
                        val preferredTcp = if (bizPort != null && bizPort > 0 && bizPort + 20000 <= 65535) bizPort + 20000 else 12345
                        val preferredHttp = if (bizPort != null && bizPort > 0 && bizPort + 10000 <= 65535) bizPort + 10000 else 22222
                        LOG.info("Branch B: Native Pod $targetPod (container=${targetContainer ?: "default"}). Injecting DebugTools agent (preferred TCP=$preferredTcp, HTTP=$preferredHttp)...")
                        indicator.text = "Injecting DebugTools agent into Pod $targetPod..."

                        val injected = K8sAgentInjector.instance.injectAgent(
                            project = project,
                            context = finalContext,
                            namespace = finalNamespace,
                            pod = targetPod,
                            container = targetContainer,
                            remoteTcp = preferredTcp,
                            remoteHttp = preferredHttp,
                            indicator = indicator
                        )
                        actualRemoteTcp = injected.first
                        actualRemoteHttp = injected.second
                    }

                    // Step 2: Establish dynamic port-forward tunnel
                    // Local port allocation is converged exclusively into startTunnel to prevent TOCTOU drift
                    indicator.text = "Establishing port-forward tunnel..."
                    indicator.fraction = 0.85

                    val portForwardManager = K8sPortForwardManager.getInstance(project)
                    val session = portForwardManager.startTunnel(
                        context = finalContext,
                        namespace = finalNamespace,
                        podName = targetPod,
                        targetName = finalTarget.displayName,
                        localTcp = userInputTcp,
                        remoteTcp = actualRemoteTcp,
                        localHttp = userInputHttp,
                        remoteHttp = actualRemoteHttp,
                        autoAllocateLocalPorts = autoPort
                    )

                    val actualLocalTcp = session.localTcpPort
                    val actualLocalHttp = session.localHttpPort

                    // Verify HTTP endpoint through the established tunnel before attaching client
                    indicator.text = "Verifying tunnel connectivity to remote application (127.0.0.1:$actualLocalHttp)..."
                    indicator.fraction = 0.95
                    var httpReady = false
                    var lastHttpError: Exception? = null
                    for (i in 1..20) {
                        if (indicator.isCanceled) break
                        try {
                            val conn = java.net.URI("http://127.0.0.1:$actualLocalHttp/getApplicationName").toURL().openConnection() as java.net.HttpURLConnection
                            conn.connectTimeout = 1000
                            conn.readTimeout = 1000
                            conn.requestMethod = "GET"
                            val code = conn.responseCode
                            conn.disconnect()
                            if (code == 200) {
                                httpReady = true
                                break
                            }
                        } catch (e: Exception) {
                            lastHttpError = e
                            Thread.sleep(500)
                        }
                    }

                    if (indicator.isCanceled) {
                        portForwardManager.stopTunnel(
                            podName = targetPod,
                            localTcpPort = actualLocalTcp,
                            targetName = finalTarget.displayName,
                            namespace = finalNamespace,
                            context = finalContext
                        )
                        return
                    }

                    if (!httpReady) {
                        portForwardManager.stopTunnel(
                            podName = targetPod,
                            localTcpPort = actualLocalTcp,
                            targetName = finalTarget.displayName,
                            namespace = finalNamespace,
                            context = finalContext
                        )
                        throw RuntimeException("Target application did not respond on http://127.0.0.1:$actualLocalHttp/getApplicationName within 10s: ${lastHttpError?.message ?: "HTTP 200 expected"}")
                    }

                    indicator.fraction = 1.0
                    indicator.text = "Connected successfully!"

                    // 3. Auto connect DebugTools Client directly and backfill actual allocated ports into UI
                    ApplicationManager.getApplication().invokeLater({
                        try {
                            isUpdatingUI = true
                            tcpPortField.text = actualLocalTcp.toString()
                            httpPortField.text = actualLocalHttp.toString()
                        } finally {
                            isUpdatingUI = false
                        }
                        DebugToolsAttachUtils.attachRemote(
                            project = project,
                            host = "127.0.0.1",
                            tcpPort = actualLocalTcp,
                            httpPort = actualLocalHttp,
                            remark = "k8s:${finalTarget.displayName}",
                            k8sMetadata = ProjectState.K8sConnectionMetadata(
                                context = finalContext,
                                namespace = finalNamespace,
                                podName = targetPod,
                                targetName = finalTarget.displayName,
                                container = targetContainer,
                                remoteTcpPort = actualRemoteTcp,
                                remoteHttpPort = actualRemoteHttp,
                            )
                        )
                    }, ModalityState.any())
                } catch (e: Exception) {
                    LOG.error("Failed to connect to K8s target", e)
                    ApplicationManager.getApplication().invokeLater({
                        Messages.showErrorDialog(project, "Failed to connect to K8s target: ${e.message}", "K8s Debug Connection Error")
                    }, ModalityState.any())
                }
            }
        })
    }
}
