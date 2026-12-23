package dev.wifivc.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import dev.wifivc.app.MainActivity
import dev.wifivc.app.R
import dev.wifivc.app.audio.hasButtons
import dev.wifivc.engine.Link
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.SignalLevel
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerStatus

/** The line in the status bar that shows the channel and has the buttons for it. */
class RoomNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun build(state: RoomState, texts: Context): Notification {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, texts.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(texts.getString(state.title()))
            .setContentText(state.song() ?: texts.getString(R.string.app_name))
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        val actions = if (state.hasMusicButtons) {
            val playing = state.player?.status == PlayerStatus.PLAYING
            val play = if (playing) Triple(RoomService.PAUSE, R.string.action_pause, R.drawable.ic_pause)
            else Triple(RoomService.PLAY, R.string.action_play, R.drawable.ic_play)
            listOf(play, Triple(RoomService.NEXT, R.string.action_next, R.drawable.ic_next))
        } else {
            emptyList()
        } + state.muteAction() + Triple(RoomService.LEAVE, R.string.action_leave, R.drawable.ic_leave)
        // The look of a player has room for all buttons, and shows the most important ones without opening the notification.
        val first = setOf(0, actions.size - 2, actions.size - 1)
        builder.setStyle(Notification.MediaStyle().setShowActionsInCompactView(*first.toIntArray()))
        actions.forEach { (action, text, icon) ->
            val intent = PendingIntent.getService(context, 0, RoomService.intent(context, action), PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(Notification.Action.Builder(Icon.createWithResource(context, icon), texts.getString(text), intent).build())
        }
        return builder.build()
    }

    fun show(state: RoomState, texts: Context) = manager.notify(ID, build(state, texts))

    fun remove() = manager.cancel(ID)

    private fun RoomState.title(): Int = when (link) {
        Link.Connected -> when (signal) {
            SignalLevel.WEAK, SignalLevel.EDGE -> R.string.status_weak
            else -> if (muted) R.string.status_muted else R.string.status_connected
        }
        Link.Connecting -> R.string.status_connecting
        Link.Waiting -> R.string.status_lost
        Link.Offline, is Link.Failed -> R.string.status_offline
    }

    private fun RoomState.song(): String? = player?.takeIf { it.status == PlayerStatus.PLAYING }?.item?.track?.title

    private fun RoomState.muteAction() =
        if (muted) Triple(RoomService.UNMUTE, R.string.action_unmute, R.drawable.ic_mic) else Triple(RoomService.MUTE, R.string.action_mute, R.drawable.ic_mic_off)

    companion object {
        const val ID = 1
        private const val CHANNEL = "room"
    }
}

/** This phone is the host, its DJ is in the channel, and there is a song that plays or waits. */
internal val RoomState.hasMusicButtons: Boolean
    get() = hub?.isMine == true && members.any { it.kind == MemberKind.DJ } && (player?.item != null || queue.isNotEmpty()) && app.hasButtons
