package dev.wifivc.app.ui.diagnostics

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.R
import dev.wifivc.app.audio.AudioRouter
import dev.wifivc.app.core.Message
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.Problem
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.network.WifiLink
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.SettingsStore
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val room: VoiceRoom,
    settings: SettingsStore,
    router: AudioRouter,
    wifi: WifiLink,
    host: HostControl,
    private val messages: Messages,
) : ViewModel() {
    /** Once a second, and only while somebody looks. */
    private val ticks = flow {
        while (true) {
            emit(Unit)
            delay(REFRESH_MS)
        }
    }

    val ui: StateFlow<DiagnosticsUi?> = combine(room.state, settings.settings, router.view, host.status, ticks) { state, all, audio, hosting, _ ->
        diagnosticsUi(state, all, audio, wifi.state.value, wifi.signal(), wifi.batteryPercent(), room.engine.connectionStats(), hosting, room.engine.recentLog())
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    /** Writes what the screen shows into the file that the rider has chosen. */
    fun save(file: Uri) {
        val text = ui.value?.fileText() ?: return
        viewModelScope.launch {
            val written = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(file)?.bufferedWriter()?.use { it.write(text) }
                    null
                } catch (e: IOException) {
                    e.message.orEmpty()
                }
            }
            messages.show(if (written == null) Message.News(R.string.diag_saved) else Message.Trouble(Problem.Other(written)))
        }
    }

    private companion object {
        const val REFRESH_MS = 1_000L
        const val KEEP_MS = 5_000L
    }
}
