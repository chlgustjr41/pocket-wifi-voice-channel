package dev.wifivc.app.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Choices
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.shortPrint
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes

internal class ServerActions(
    val choose: (String) -> Unit,
    val add: () -> Unit,
    val edit: ((ServerDraft) -> ServerDraft) -> Unit,
    val find: () -> Unit,
    val save: () -> Unit,
    val delete: () -> Unit,
)

@Composable
fun ServerScreen(onBack: () -> Unit, model: ServerViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    LaunchedEffect(model) { model.open() }
    val actions = ServerActions(model::choose, model::add, model::edit, model::find, model::save, model::delete)
    ui?.let { ServerContent(it, actions, onBack) }
}

@Composable
internal fun ServerContent(ui: ServerUi, actions: ServerActions, onBack: () -> Unit) {
    val draft = ui.draft
    var asking by rememberSaveable { mutableStateOf(false) }
    var shown by rememberSaveable { mutableStateOf(false) }
    Screen(stringResource(R.string.server_title), onBack) {
        val inUse = listOfNotNull(stringResource(R.string.server_in_use), ui.channel).joinToString(" · ")
        val unnamed = stringResource(R.string.server_new)
        Choices(
            ui.servers.map { Triple(it.id, it.title().ifBlank { unnamed }, inUse.takeIf { _ -> it.id == ui.activeId }) },
            draft.id,
            actions.choose,
        )
        GloveButton(stringResource(R.string.server_add), R.drawable.ic_plus, actions.add, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
        Card(title = stringResource(R.string.server_edit)) {
            Field(
                stringResource(R.string.server_name),
                draft.label,
                { v -> actions.edit { it.copy(label = v) } },
                hint = if (draft.isPreset && draft.label.isBlank()) stringResource(R.string.server_name_empty, ui.servers.first { it.id == draft.id }.copy(label = "").title()) else null,
            )
            Field(
                stringResource(R.string.server_address),
                draft.host,
                { v -> actions.edit { it.copy(host = v) } },
                error = if (ui.errors.host) stringResource(R.string.server_address_error) else null,
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            GloveButton(stringResource(R.string.server_find), R.drawable.ic_search, actions.find, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
            Field(
                stringResource(R.string.server_port),
                draft.port,
                { v -> actions.edit { it.copy(port = v.filter(Char::isDigit).take(PORT_DIGITS)) } },
                error = if (ui.errors.port) stringResource(R.string.server_port_error) else null,
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Password(
                stringResource(R.string.server_password),
                draft.voicePassword,
                saved = draft.hasVoicePassword && !draft.removeVoicePassword,
                shown = shown,
                hint = null,
                onType = { v -> actions.edit { it.copy(voicePassword = v, removeVoicePassword = false) } },
                onRemove = { actions.edit { it.copy(voicePassword = "", removeVoicePassword = true) } },
            )
            Password(
                stringResource(R.string.server_admin_password),
                draft.adminPassword,
                saved = draft.hasAdminPassword && !draft.removeAdminPassword,
                shown = shown,
                hint = stringResource(R.string.server_admin_hint),
                onType = { v -> actions.edit { it.copy(adminPassword = v, removeAdminPassword = false) } },
                onRemove = { actions.edit { it.copy(adminPassword = "", removeAdminPassword = true) } },
            )
            if (draft.voicePassword.isNotEmpty() || draft.adminPassword.isNotEmpty()) {
                GloveButton(
                    stringResource(if (shown) R.string.server_hide else R.string.server_show),
                    if (shown) R.drawable.ic_lock else R.drawable.ic_unlock,
                    { shown = !shown },
                    Modifier.fillMaxWidth(),
                    height = Sizes.indoorTouch,
                )
            }
            val print = ui.fingerprint
            if (print == null) {
                Hint(stringResource(R.string.server_certificate_none))
            } else {
                Fact(stringResource(R.string.server_certificate), print.shortPrint())
                GloveButton(
                    stringResource(R.string.server_forget),
                    R.drawable.ic_trash,
                    { actions.edit { it.copy(forgetCertificate = true) } },
                    Modifier.fillMaxWidth(),
                    height = Sizes.indoorTouch,
                )
            }
        }
        MainButton(stringResource(R.string.server_save), R.drawable.ic_check, actions.save)
        if (ui.joined) Hint(stringResource(R.string.server_join_again))
        if (!draft.isPreset) {
            if (asking) {
                ConfirmCard(
                    stringResource(R.string.server_delete_ask),
                    stringResource(R.string.server_delete),
                    onYes = {
                        asking = false
                        actions.delete()
                    },
                    onNo = { asking = false },
                )
            } else {
                GloveButton(stringResource(R.string.server_delete), R.drawable.ic_trash, { asking = true }, Modifier.fillMaxWidth(), LocalPalette.current.danger, Sizes.indoorTouch)
            }
        }
    }
}

/** A saved password is never shown. Typing replaces it. */
@Composable
private fun Password(label: String, typed: String, saved: Boolean, shown: Boolean, hint: String?, onType: (String) -> Unit, onRemove: () -> Unit) {
    Field(
        label,
        typed,
        onType,
        hint = if (saved) stringResource(R.string.server_password_saved) else hint,
        secret = !shown,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    if (saved) GloveButton(stringResource(R.string.server_password_remove), R.drawable.ic_trash, onRemove, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
}

private const val PORT_DIGITS = 5
