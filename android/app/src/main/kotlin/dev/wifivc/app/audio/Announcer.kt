package dev.wifivc.app.audio

import android.content.Context
import androidx.annotation.StringRes
import dev.wifivc.app.R
import dev.wifivc.app.settings.Alerts
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.engine.Notice
import dev.wifivc.engine.SignalLevel
import dev.wifivc.engine.TalkMode
import dev.wifivc.engine.model.RangeChange

/** What a notice sounds like: a signal, and maybe some words. */
internal class Announcement(val cue: Cue, @param:StringRes val words: Int? = null, val name: String? = null)

/** Null when the rider does not need to hear it, or has switched it off. */
internal fun announcement(notice: Notice, alerts: Alerts, mode: TalkMode): Announcement? = when (notice) {
    Notice.TalkStarted -> Announcement(Cue.TalkStart).takeIf { alerts.voiceSound || mode != TalkMode.VOICE }
    Notice.TalkStopped -> Announcement(Cue.TalkStop).takeIf { alerts.voiceSound || mode != TalkMode.VOICE }
    Notice.TalkTimedOut -> Announcement(Cue.TalkStop, R.string.say_talk_timed_out)
    Notice.TalkRefused -> Announcement(Cue.Refused)
    Notice.Connected -> Announcement(Cue.Connected, R.string.say_connected).takeIf { alerts.connection }
    Notice.Reconnected -> Announcement(Cue.Connected, R.string.say_reconnected).takeIf { alerts.connection }
    Notice.ConnectionLost -> Announcement(Cue.Lost, R.string.say_connection_lost).takeIf { alerts.connection }
    is Notice.Signal -> when (notice.level) {
        SignalLevel.WEAK -> Announcement(Cue.Warning, R.string.say_signal_weak)
        SignalLevel.EDGE -> Announcement(Cue.Warning, R.string.say_signal_edge)
        SignalLevel.GOOD -> Announcement(Cue.Note, R.string.say_signal_good)
        SignalLevel.LOST, SignalLevel.UNKNOWN -> null
    }.takeIf { alerts.mySignal }
    is Notice.Rider -> when (notice.change) {
        RangeChange.LEFT -> Announcement(Cue.Warning, R.string.say_rider_left, notice.name)
        RangeChange.AT_RISK -> Announcement(Cue.Warning, R.string.say_rider_at_risk, notice.name)
        RangeChange.BACK -> Announcement(Cue.Note, R.string.say_rider_back, notice.name)
    }.takeIf { alerts.riders }
    is Notice.PinNeeded, is Notice.PinWrong, is Notice.OtherHost, is Notice.HubRefused, is Notice.MusicFailed,
    is Notice.MusicLimited, is Notice.Denied, is Notice.PrivateText, is Notice.HubFound, is Notice.NewServer,
    -> null
}

/** Tells riders what happened without making them look. */
class Announcer(private val cues: CuePlayer, private val speech: Speech) {
    /** [texts] speaks the language of the app. */
    fun announce(notice: Notice, settings: AppSettings, texts: Context) {
        val what = announcement(notice, settings.alerts, settings.talk.mode) ?: return
        cues.play(what.cue)
        if (settings.alerts.speech && what.words != null) speech.say(texts.getString(what.words, what.name.orEmpty()))
    }
}
