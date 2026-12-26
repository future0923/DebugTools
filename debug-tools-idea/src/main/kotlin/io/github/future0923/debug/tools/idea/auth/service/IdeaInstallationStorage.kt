package io.github.future0923.debug.tools.idea.auth.service

import com.intellij.ide.util.PropertiesComponent
import java.time.LocalDate
import java.util.UUID

object IdeaInstallationStorage {

    private const val INSTALLATION_ID_KEY = "debug.tools.installation.id"
    private const val LAST_UPDATE_CHECK_DATE_KEY = "debug.tools.update.check.date"
    private const val LAST_NOTIFIED_UPDATE_VERSION_KEY = "debug.tools.update.notified.version"
    private const val LAST_ACTIVE_REPORT_DATE_KEY = "debug.tools.active.report.date"

    fun installationId(): String {
        val properties = PropertiesComponent.getInstance()
        val existing = properties.getValue(INSTALLATION_ID_KEY)
        if (!existing.isNullOrBlank()) {
            return existing
        }
        val generated = UUID.randomUUID().toString()
        properties.setValue(INSTALLATION_ID_KEY, generated)
        return generated
    }

    fun shouldCheckToday(today: LocalDate = LocalDate.now()): Boolean {
        return PropertiesComponent.getInstance().getValue(LAST_UPDATE_CHECK_DATE_KEY) != today.toString()
    }

    fun markChecked(today: LocalDate = LocalDate.now()) {
        PropertiesComponent.getInstance().setValue(LAST_UPDATE_CHECK_DATE_KEY, today.toString())
    }

    /**
     * 同一插件版本只弹一次升级提醒，避免用户暂不升级时每天被重复打扰。
     */
    fun shouldNotifyUpdateVersion(version: String): Boolean {
        val normalizedVersion = version.trim()
        if (normalizedVersion.isBlank()) {
            return true
        }
        return PropertiesComponent.getInstance().getValue(LAST_NOTIFIED_UPDATE_VERSION_KEY) != normalizedVersion
    }

    fun markUpdateVersionNotified(version: String) {
        val normalizedVersion = version.trim()
        if (normalizedVersion.isNotBlank()) {
            PropertiesComponent.getInstance().setValue(LAST_NOTIFIED_UPDATE_VERSION_KEY, normalizedVersion)
        }
    }

    fun shouldReportActiveToday(today: LocalDate = LocalDate.now()): Boolean {
        return PropertiesComponent.getInstance().getValue(LAST_ACTIVE_REPORT_DATE_KEY) != today.toString()
    }

    fun markActiveReported(today: LocalDate = LocalDate.now()) {
        PropertiesComponent.getInstance().setValue(LAST_ACTIVE_REPORT_DATE_KEY, today.toString())
    }
}
