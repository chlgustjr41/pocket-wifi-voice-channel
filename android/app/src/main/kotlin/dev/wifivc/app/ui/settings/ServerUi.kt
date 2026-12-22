package dev.wifivc.app.ui.settings

import dev.wifivc.app.settings.Server

/** What the rider is editing. Nothing is saved before the rider says so. */
data class ServerDraft(
    val id: String,
    val label: String,
    val host: String,
    val port: String,
    /** What was typed. A password that is already saved is never read back. */
    val voicePassword: String = "",
    val adminPassword: String = "",
    val hasVoicePassword: Boolean = false,
    val hasAdminPassword: Boolean = false,
    val removeVoicePassword: Boolean = false,
    val removeAdminPassword: Boolean = false,
    val forgetCertificate: Boolean = false,
    /** Not in the list of servers yet. */
    val isNew: Boolean = false,
) {
    val isPreset: Boolean get() = id == Server.SLOPE || id == Server.HOME
}

data class ServerErrors(val host: Boolean = false, val port: Boolean = false) {
    val any: Boolean get() = host || port
}

data class ServerUi(
    val servers: List<Server>,
    /** The one that the voice channel uses. */
    val activeId: String,
    val draft: ServerDraft,
    val errors: ServerErrors,
    /** Joined, or trying to: saving joins again. */
    val joined: Boolean,
    /** Where this rider is on the server in use. */
    val channel: String? = null,
) {
    /** The one that stays after saving. Joining can add it while this screen is open. */
    val fingerprint: String? get() = servers.firstOrNull { it.id == draft.id }?.fingerprint.takeUnless { draft.forgetCertificate }
}

internal fun Server.toDraft(hasVoicePassword: Boolean, hasAdminPassword: Boolean) =
    ServerDraft(id, label, host, port.toString(), hasVoicePassword = hasVoicePassword, hasAdminPassword = hasAdminPassword)

internal fun isValidHost(host: String): Boolean = host.isNotBlank() && host.none { it.isWhitespace() }

internal fun ServerDraft.errors(): ServerErrors =
    ServerErrors(host = !isValidHost(host), port = port.toIntOrNull()?.let { it !in 1..MAX_PORT } ?: true)

/** The certificate stays with a new address. So the app asks before it sends the saved password to another server. */
internal fun ServerDraft.toServer(saved: Server?) =
    Server(id, label.trim(), host.trim(), port.toInt(), saved?.fingerprint.takeUnless { forgetCertificate }, saved?.wifi.takeIf { saved?.host == host.trim() })

private const val MAX_PORT = 65_535
