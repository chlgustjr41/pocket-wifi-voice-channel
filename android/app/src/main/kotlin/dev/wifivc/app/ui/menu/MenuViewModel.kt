package dev.wifivc.app.ui.menu

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.audio.Cue
import dev.wifivc.app.audio.CuePlayer
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.service.RoomService
import dev.wifivc.engine.Link
import dev.wifivc.engine.RoomState
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class MenuUi(
    /** Joined, or trying to. */
    val joined: Boolean = false,
    val connected: Boolean = false,
    val muted: Boolean = false,
    /** Hears nothing and says nothing. */
    val silent: Boolean = false,
)

@HiltViewModel
class MenuViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val room: VoiceRoom,
    private val cues: CuePlayer,
) : ViewModel() {
    val ui: StateFlow<MenuUi> = room.state.map { it.toUi() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, room.state.value.toUi())

    private fun RoomState.toUi() =
        MenuUi(link != Link.Offline, link == Link.Connected, muted, deafened)

    fun mute(on: Boolean) = setSilence(muted = on, silent = false)

    fun silence(on: Boolean) = setSilence(muted = on, silent = on)

    private fun setSilence(muted: Boolean, silent: Boolean) {
        room.engine.setSilence(muted, silent)
        cues.play(if (muted) Cue.Muted else Cue.Unmuted)
    }

    fun leave() = RoomService.leave(context)
}
