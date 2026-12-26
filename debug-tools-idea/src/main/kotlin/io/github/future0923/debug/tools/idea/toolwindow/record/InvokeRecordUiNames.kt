package io.github.future0923.debug.tools.idea.toolwindow.record

import com.intellij.openapi.actionSystem.DataKey
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionSystemCompat

internal const val EMPTY_DETAIL_PROPORTION = 0.65f
internal const val CONTENT_DETAIL_PROPORTION = 0.15f

internal const val INVOKE_RECORD_PANEL_NAME = "debug-tools-invoke-record-panel"
internal const val INVOKE_RECORD_CONTENT_NAME = "debug-tools-invoke-record-content"
internal const val INVOKE_RECORD_WORKSPACE_NAME = "debug-tools-invoke-record-workspace"
internal const val INVOKE_RECORD_TABLE_NAME = "debug-tools-invoke-record-table"
internal const val INVOKE_RECORD_TREE_NAME = "debug-tools-invoke-record-tree"
internal const val INVOKE_RECORD_TREE_SCROLL_NAME = "debug-tools-invoke-record-tree-scroll"
internal const val INVOKE_RECORD_TOOLBAR_NAME = "debug-tools-invoke-record-toolbar"
internal const val INVOKE_RECORD_RESULT_CONTAINER_NAME = "debug-tools-invoke-record-result-container"
internal const val INVOKE_RECORD_RESULT_PANEL_NAME = "debug-tools-invoke-record-result-panel"
internal const val INVOKE_RECORD_RESULT_HEADER_NAME = "debug-tools-invoke-record-result-header"
internal const val INVOKE_RECORD_RESULT_CLOSE_TOOLBAR_NAME = "debug-tools-invoke-record-result-close-toolbar"
internal const val INVOKE_RECORD_RESULT_METHOD_NAME = "debug-tools-invoke-record-result-method"
internal const val INVOKE_RECORD_RESULT_META_NAME = "debug-tools-invoke-record-result-meta"
internal const val INVOKE_RECORD_RESULT_TABS_NAME = "debug-tools-invoke-record-result-tabs"
internal const val INVOKE_RECORD_RESULT_JSON_NAME = "debug-tools-invoke-record-result-json-editor"
internal const val INVOKE_RECORD_RESULT_CONSOLE_NAME = "debug-tools-invoke-record-result-console"
internal const val INVOKE_RECORD_REQUEST_PANEL_NAME = "debug-tools-invoke-record-request-panel"
internal const val INVOKE_RECORD_RESULT_KIND_PROPERTY = "debug-tools-invoke-record-result-kind"
internal const val INVOKE_RECORD_RESULT_KIND_EMPTY = "debug-tools-invoke-record-result-empty"
internal const val INVOKE_RECORD_RESULT_KIND_JSON = "debug-tools-invoke-record-result-json"
internal const val INVOKE_RECORD_RESULT_KIND_CONSOLE = "debug-tools-invoke-record-result-console"
internal const val INVOKE_RECORD_RESULT_KIND_TABS = "debug-tools-invoke-record-result-tabs"
internal const val INVOKE_RECORD_RESULT_KIND_REQUEST = "debug-tools-invoke-record-result-request"
internal const val INVOKE_RECORD_ACTION_CLASSES_PROPERTY = "debug-tools-invoke-record-action-classes"
internal const val INVOKE_RECORD_TOOLBAR_ACTION_CLASSES_PROPERTY = "debug-tools-invoke-record-toolbar-action-classes"
internal const val INVOKE_RECORD_RESULT_CLOSE_ACTION_CLASSES_PROPERTY = "debug-tools-invoke-record-result-close-action-classes"
internal const val INVOKE_RECORD_POPUP_ACTION_CLASSES_PROPERTY = "debug-tools-invoke-record-popup-action-classes"
internal const val INVOKE_RECORD_POPUP_MENU_PROPERTY = "debug-tools-invoke-record-popup-menu"
internal const val INVOKE_RECORD_POPUP_RECORD_PROPERTY = "debug-tools-invoke-record-popup-record"
internal const val INVOKE_RECORD_PANEL_PROPERTY = "debug-tools-invoke-record-panel"
internal val INVOKE_RECORD_PANEL_DATA_KEY: DataKey<InvokeRecordPanel> =
    DebugToolsActionSystemCompat.dataKey("debug-tools-invoke-record-panel")
internal const val DEBUG_TOOLS_TEXT_PROPERTY = "debug-tools-text"
