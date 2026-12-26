package io.github.future0923.debug.tools.idea.ui.main

import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.dsl.builder.*
import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState

/**
 * @author future0923
 */
class TraceMethodPanel constructor(
    private val setting: Boolean = true,
    private val traceMethodTextKey: String = "setting.trace.method",
    private val traceChange: ((Boolean) -> Unit)? = null
) {

    private val state = DebugToolsGlobalSettingState.getInstance()

    private val form = TraceMethodForm()

    val component: DialogPanel = panel {
        lateinit var traceMethodRow: Cell<JBCheckBox>

        row {
            traceMethodRow = checkBox(DebugToolsBundle.message(traceMethodTextKey))
                .bindSelected(form::traceMethod)
                .onChanged { traceChange?.invoke(it.isSelected) }
                .apply {
                    if (setting) {
                        comment(DebugToolsBundle.message("setting.trace.method.comment"))
                    }
                }
        }

        indent {
            row(DebugToolsBundle.message("trace.method.panel.max.depth")) {
                spinner(1..Int.MAX_VALUE, 1)
                    .bindIntValue(form::traceMaxDepth)
                    .align(AlignX.LEFT)
            }

            row {
                checkBox(DebugToolsBundle.message("trace.method.panel.mybatis")).bindSelected(form::traceMyBatis)

                checkBox(DebugToolsBundle.message("trace.method.panel.sql")).bindSelected(form::traceSQL)

                checkBox(DebugToolsBundle.message("trace.method.panel.skip.get.set.method")).bindSelected(form::traceSkipStartGetSetCheckBox)
            }

            row(DebugToolsBundle.message("trace.method.panel.business.package")) {
                textField()
                    .bindText(form::traceBusinessPackageRegexp)
                    .columns(COLUMNS_MEDIUM)
                    .resizableColumn()
            }

            row(DebugToolsBundle.message("trace.method.panel.ignore.package")) {
                textField()
                    .bindText(form::traceIgnorePackageRegexp)
                    .columns(COLUMNS_MEDIUM)
                    .resizableColumn()
            }
        }.apply {
            if (setting) {
                enabledIf(traceMethodRow.selected)
            } else {
                visibleIf(traceMethodRow.selected)
            }
        }
    }

    fun reset() {
        form.fromDto(state.traceMethodDTO)
        component.reset()
    }

    fun apply() {
        component.apply()
        state.traceMethodDTO = form.toDto()
    }

    fun isModified(): Boolean {
        return component.isModified()
    }

    fun getData(): TraceMethodDTO {
        component.apply()
        return form.toDto()
    }

    fun setData(dto: TraceMethodDTO?) {
        form.fromDto(dto)
        component.reset()
    }

    private class TraceMethodForm {
        var traceMethod: Boolean = false
        var traceMaxDepth: Int = 1
        var traceMyBatis: Boolean = false
        var traceSQL: Boolean = false
        var traceSkipStartGetSetCheckBox: Boolean = false
        var traceBusinessPackageRegexp: String = ""
        var traceIgnorePackageRegexp: String = ""

        fun fromDto(dto: TraceMethodDTO?) {
            val value = dto ?: TraceMethodDTO()
            traceMethod = value.traceMethod ?: false
            traceMaxDepth = value.traceMaxDepth ?: 1
            traceMyBatis = value.traceMyBatis ?: false
            traceSQL = value.traceSQL ?: false
            traceSkipStartGetSetCheckBox = value.traceSkipStartGetSetCheckBox ?: false
            traceBusinessPackageRegexp = value.traceBusinessPackageRegexp.orEmpty()
            traceIgnorePackageRegexp = value.traceIgnorePackageRegexp.orEmpty()
        }

        fun toDto(): TraceMethodDTO {
            return TraceMethodDTO().apply {
                traceMethod = this@TraceMethodForm.traceMethod
                traceMaxDepth = this@TraceMethodForm.traceMaxDepth
                traceMyBatis = this@TraceMethodForm.traceMyBatis
                traceSQL = this@TraceMethodForm.traceSQL
                traceSkipStartGetSetCheckBox = this@TraceMethodForm.traceSkipStartGetSetCheckBox
                traceBusinessPackageRegexp = this@TraceMethodForm.traceBusinessPackageRegexp
                traceIgnorePackageRegexp = this@TraceMethodForm.traceIgnorePackageRegexp
            }
        }
    }

}
