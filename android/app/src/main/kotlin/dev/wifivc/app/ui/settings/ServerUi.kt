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
    val fingerprint: String? = null,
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
)

internal fun Server.toDraft(hasVoicePassword: Boolean, hasAdminPassword: Boolean) =
    ServerDraft(id, label, host, port.toString(), hasVoicePassword = hasVoicePassword, hasAdminPassword = hasAdminPassword, fingerprint = fingerprint)

internal fun isValidHost(host: String): Boolean = host.isNotBlank() && host.none { it.isWhitespace() }

internal fun ServerDraft.errors(): ServerErrors =
    ServerErrors(host = !isValidHost(host), port = port.toIntOrNull()?.let { it !in 1..MAX_PORT } ?: true)

/** A changed address may belong to another server, so the old certificate does not count any more. */
internal fun ServerDraft.toServer(before: Server?): Server {
    val address = host.trim()
    val number = port.toInt()
    val same = before != null && before.host == address && before.port == number
    return Server(id, label.trim().takeUnless { isPreset }.orEmpty(), address, number, fingerprint.takeIf { same })
}

private const val MAX_PORT = 65_535
