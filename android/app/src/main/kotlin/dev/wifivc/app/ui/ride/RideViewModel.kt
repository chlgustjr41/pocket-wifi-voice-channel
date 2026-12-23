package dev.wifivc.app.ui.ride

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.audio.AudioRouter
import dev.wifivc.app.core.Message
import dev.wifivc.app.R
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.mayRecord
import dev.wifivc.app.core.orTell
import dev.wifivc.app.core.result
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.network.WifiLink
import dev.wifivc.app.network.wifiView
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.service.RoomService
import dev.wifivc.app.settings.BoardStore
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.settings.saved
import dev.wifivc.app.ui.riders.withRiderVolume
import dev.wifivc.engine.Link
import dev.wifivc.app.ui.music.ProgressClock
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.Race
import dev.wifivc.engine.model.RunState
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class RideViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val room: VoiceRoom,
    private val settings: SettingsStore,
    private val messages: Messages,
    private val host: HostControl,
    private val boards: BoardStore,
    router: AudioRouter,
    wifi: WifiLink,
) : ViewModel() {
    private val mayRecord = MutableStateFlow(context.mayRecord())
    private val refreshed = MutableStateFlow(0)
    private var runningSince: Long? = null

    private val phone = combine(
        flow {
            while (true) {
                emit(wifi.signal())
                delay(REFRESH_MS)
            }
        },
        mayRecord,
        wifi.state,
        settings.settings.map { it.server }.distinctUntilChanged(),
        refreshed,
    ) { signal, mayRecord, network, server, _ ->
        PhoneView(signal, mayRecord, wifiView(network, wifi.name(), server.host, server.wifi, wifi.nameHidden()))
    }

    val ui: StateFlow<RideUi?> = combine(room.state, settings.settings, router.view, phone, room.chat.chat) { room, all, audio, phone, chat ->
        rideUi(room, all, audio, phone, chat.unread).withClock()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    /** The hub measures the time. This one is only for the button. */
    private fun RideUi.withClock(): RideUi {
        runningSince = if (run?.state == RunState.RUNNING) runningSince ?: SystemClock.elapsedRealtime() else null
        return copy(run = run?.copy(since = runningSince))
    }

    /** Who speaks and how loud. It only asks while somebody looks. */
    val voices: Flow<Voices> = flow {
        var voices = Voices()
        while (true) {
            voices = voices.next(room.engine.voiceLevels())
            emit(voices)
            delay(Voices.EVERY_MS)
        }
    }.distinctUntilChanged()

    private val clock = ProgressClock(SystemClock::elapsedRealtime)

    /** Where the song is. It only counts while somebody looks. */
    val songPosition: Flow<Long> = combine(
        room.state,
        flow {
            while (true) {
                emit(Unit)
                delay(SONG_MS)
            }
        },
    ) { state, _ -> clock.positionMs(state.player) }.distinctUntilChanged()

    fun join() = RoomService.join(context)

    fun leave() = RoomService.leave(context)

    /** The rider may have allowed something, or switched the location on. */
    fun refresh() = refreshed.update { it + 1 }

    /** After Android has asked the rider, or when the rider comes back from the settings. */
    fun microphoneAnswered() {
        mayRecord.value = context.mayRecord()
        if (mayRecord.value && room.state.value.link != Link.Offline) RoomService.microphoneAllowed(context)
    }

    fun talk(down: Boolean) = room.engine.talkKey(down)

    /** For screen readers, which cannot hold a button. */
    fun toggleTalk() = room.engine.talkButton()

    fun setMuted(muted: Boolean) = room.engine.setSilence(muted, deafened = false)

    fun setSilent(silent: Boolean) = room.engine.setSilence(muted = silent, deafened = silent)

    fun player(action: PlayerAction) {
        viewModelScope.launch { room.ask { player(action) }.orTell(messages) }
    }

    fun changeChannel(id: UInt) = room.engine.joinChannel(id)

    /** The hub listens for "/go" and "/goal" in the chat. */
    fun say(word: String) {
        viewModelScope.launch { room.sendChat(word).orTell(messages) }
    }

    fun startRace(slope: Slope?, korean: Boolean) {
        host.startRace(slope, korean).orTell(messages)
    }

    fun stopRace() {
        host.stopRace().orTell(messages)
    }

    fun resetRace() {
        host.resetRace().orTell(messages)
    }

    fun deleteRace(id: ULong) {
        host.deleteRace(id).orTell(messages)
    }

    /** On this phone, also when the group is gone. */
    fun keepRace(race: Race, title: String) {
        viewModelScope.launch {
            boards.save(race.saved(title))
            messages.show(Message.News(R.string.race_kept))
        }
    }

    fun setMusic(on: Boolean) {
        viewModelScope.launch { settings.change { it.copy(musicOn = on) } }
    }

    fun setMusicVolume(volume: Int) {
        viewModelScope.launch { settings.change { it.copy(musicVolume = volume) } }
    }

    fun setVolume(name: String, volume: Int) {
        viewModelScope.launch { settings.change { it.copy(riderVolumes = withRiderVolume(it.riderVolumes, name, volume)) } }
    }

    fun setMicVolume(volume: Int) {
        viewModelScope.launch { settings.change { it.copy(micVolume = volume) } }
    }

    fun remove(memberId: String) {
        result { room.engine.kick(memberId) }.orTell(messages)
    }

    private companion object {
        const val REFRESH_MS = 2_000L
        const val SONG_MS = 500L
        const val KEEP_MS = 5_000L
    }
}
