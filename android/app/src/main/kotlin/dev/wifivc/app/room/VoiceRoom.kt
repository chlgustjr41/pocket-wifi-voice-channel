package dev.wifivc.app.room

import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.audio.MusicApp
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.AppScope
import dev.wifivc.app.core.Problem
import dev.wifivc.app.core.result
import dev.wifivc.engine.Engine
import dev.wifivc.engine.Link
import dev.wifivc.engine.Listener
import dev.wifivc.engine.Notice
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.SignalLevel
import dev.wifivc.engine.model.ChatMessage
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.Role
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The voice channel as the rest of the app sees it. The only place that talks to the Rust engine. */
@Singleton
class VoiceRoom @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicApp: MusicApp,
    @AppScope scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(EMPTY_ROOM)
    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val state: StateFlow<RoomState> = _state
    val notices: SharedFlow<Notice> = _notices
    val chat = ChatLog()

    private val listener = object : Listener {
        override fun onState(state: RoomState) {
            _state.value = state
        }

        override fun onNotice(notice: Notice) {
            if (notice is Notice.PrivateText) chat.addPrivate(notice.name, notice.text)
            _notices.tryEmit(notice)
        }

        override fun onChat(message: ChatMessage) = chat.add(message)

        override fun onChatRemoved(until: ULong) = chat.remove(until)

        override fun openSong(location: String): Int = try {
            context.contentResolver.openFileDescriptor(location.toUri(), "r")?.detachFd() ?: -1
        } catch (e: IOException) {
            Log.w(TAG, "cannot open a song", e)
            -1
        } catch (e: SecurityException) {
            Log.w(TAG, "the permission for a music folder is gone", e)
            -1
        }

        override fun askApp(action: PlayerAction) = musicApp.perform(action)
    }

    /** For calls that return at once. Loading it takes a moment the first time. */
    val engine: Engine by lazy { Engine(File(context.filesDir, "engine").path, listener) }

    init {
        scope.launch { engine }
        scope.launch {
            // Somebody who joins late wants to see what was said before.
            state.map { it.hub?.takeIf { hub -> hub.role.canChat }?.url }.distinctUntilChanged().collect { hub ->
                if (hub != null) loadChat(null)
            }
        }
    }

    /** For calls that wait for the network or can be refused. */
    suspend fun <T> ask(call: suspend Engine.() -> T): AppResult<T> = withContext(Dispatchers.Default) {
        result { engine.call() }
    }

    suspend fun loadOlderChat() {
        chat.oldest()?.let { loadChat(it) }
    }

    private suspend fun loadChat(before: ULong?) {
        val page = ask { chatHistory(before) }
        if (page is AppResult.Done) chat.addPage(page.value, isNewest = before == null)
    }

    suspend fun sendChat(text: String): AppResult<Unit> {
        val state = state.value
        if (state.link != Link.Connected) return AppResult.Failed(Problem.NoAnswer)
        return ask { sendChat(text) }
    }

    private companion object {
        const val TAG = "VoiceRoom"
    }
}

/** The name of the voice channel that this rider is in. */
fun RoomState.myChannel(): String? = channels.firstOrNull { it.id == channelId }?.name

val Role?.canChat: Boolean get() = this == Role.MEMBER || this == Role.HOST

val EMPTY_ROOM = RoomState(
    link = Link.Offline,
    fingerprint = null,
    myId = null,
    channelId = null,
    channels = emptyList(),
    members = emptyList(),
    talking = false,
    micWanted = false,
    muted = false,
    deafened = false,
    hub = null,
    player = null,
    queue = emptyList(),
    app = null,
    race = null,
    races = emptyList(),
    signal = SignalLevel.UNKNOWN,
)
