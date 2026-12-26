package io.github.future0923.debug.tools.idea.client.socket

import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle

/**
 * @author future0923
 */
enum class ClientConnectState(private val messageKey: String) {
    UNATTACHED("status.unattached"),
    CONNECTING("status.connecting"),
    CONNECTED("status.connected"),
    CONNECT_FAILED("status.failed"),
    RECONNECTING("status.reconnecting"),
    STOPPED("status.stopped"),
    DISCONNECTED("status.disconnected"),
    ;

    val desc: String
        get() = DebugToolsBundle.message(messageKey)
}
