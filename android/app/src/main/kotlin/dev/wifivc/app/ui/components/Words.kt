package dev.wifivc.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.wifivc.app.R
import dev.wifivc.app.core.Problem
import dev.wifivc.app.settings.AudioMode
import dev.wifivc.app.settings.Server
import dev.wifivc.engine.LinkProblem
import dev.wifivc.engine.TalkMode
import dev.wifivc.engine.model.ErrorCode
import dev.wifivc.engine.router.Field as RouterField

// Words for things that several screens show.

@Composable
fun Problem.text(): String = when (this) {
    Problem.NoHub -> stringResource(R.string.problem_no_hub)
    Problem.NoWifi -> stringResource(R.string.problem_no_wifi)
    Problem.NoAnswer -> stringResource(R.string.problem_no_answer)
    is Problem.Refused -> code.text()
    Problem.NoRouter -> stringResource(R.string.problem_no_router)
    Problem.RouterPassword -> stringResource(R.string.problem_router_password)
    is Problem.RouterKey -> stringResource(R.string.problem_router_key)
    is Problem.RouterValue -> field.text()
    is Problem.Other -> stringResource(R.string.problem_other, reason)
}

@Composable
private fun RouterField.text(): String = stringResource(
    when (this) {
        RouterField.WIFI_NAME -> R.string.value_wifi_name
        RouterField.WIFI_PASSWORD -> R.string.value_wifi_password
        RouterField.CHANNEL -> R.string.value_channel
        RouterField.POWER -> R.string.value_power
        RouterField.VOICE_PASSWORD -> R.string.value_voice_password
        RouterField.ADMIN_PASSWORD -> R.string.value_admin_password
        RouterField.MAX_USERS -> R.string.value_max_users
        RouterField.MAX_BANDWIDTH -> R.string.value_max_bandwidth
        RouterField.NOTE -> R.string.value_note
        RouterField.HUB_ADDRESS -> R.string.value_hub_address
        RouterField.CHANNEL_NAME -> R.string.value_channel_name
    },
)

@Composable
fun ErrorCode.text(): String = stringResource(
    when (this) {
        ErrorCode.BAD_REQUEST -> R.string.refused_bad_request
        ErrorCode.UNAUTHORIZED -> R.string.refused_unauthorized
        ErrorCode.FORBIDDEN -> R.string.refused_forbidden
        ErrorCode.NOT_FOUND -> R.string.refused_not_found
        ErrorCode.WRONG_PIN -> R.string.refused_wrong_pin
        ErrorCode.NAME_TAKEN -> R.string.refused_name_taken
        ErrorCode.REMOVED -> R.string.refused_removed
        ErrorCode.BLOCKED -> R.string.refused_blocked
        ErrorCode.RATE_LIMITED -> R.string.refused_rate_limited
        ErrorCode.TOO_LARGE -> R.string.refused_too_large
        ErrorCode.NOT_AUDIO -> R.string.refused_not_audio
        ErrorCode.STORAGE_FULL -> R.string.refused_storage_full
        ErrorCode.QUEUE_FULL -> R.string.refused_queue_full
        ErrorCode.OFFLINE -> R.string.refused_offline
        ErrorCode.INTERNAL -> R.string.refused_internal
    },
)

@Composable
fun LinkProblem.title(): String = stringResource(
    when (this) {
        LinkProblem.WrongPassword -> R.string.link_wrong_password
        LinkProblem.NameInUse -> R.string.link_name_in_use
        LinkProblem.NameRefused -> R.string.link_name_refused
        is LinkProblem.CertificateChanged -> R.string.link_certificate_changed
        is LinkProblem.Kicked -> R.string.link_kicked
        is LinkProblem.Refused -> R.string.link_refused
        LinkProblem.NoAnswer -> R.string.link_no_answer
    },
)

@Composable
fun Server.title(): String = when {
    label.isNotEmpty() -> label
    id == Server.SLOPE -> stringResource(R.string.server_slope)
    id == Server.HOME -> stringResource(R.string.server_home)
    else -> host
}

@Composable
fun TalkMode.title(): String = stringResource(
    when (this) {
        TalkMode.HOLD -> R.string.zone_hold
        TalkMode.TAP -> R.string.zone_tap
        TalkMode.VOICE -> R.string.zone_voice
    },
)

@Composable
fun AudioMode.title(): String = stringResource(
    when (this) {
        AudioMode.Earwear -> R.string.sound_earwear
        AudioMode.PhoneMic -> R.string.sound_phone_mic
        AudioMode.Auto -> R.string.sound_auto
    },
)

@get:DrawableRes
val AudioMode.icon: Int
    get() = when (this) {
        AudioMode.Earwear -> R.drawable.ic_headphones
        AudioMode.PhoneMic -> R.drawable.ic_phone
        AudioMode.Auto -> R.drawable.ic_repeat
    }

/** Enough of a fingerprint to compare it by eye. */
fun String.shortPrint(): String = filter { it.isLetterOrDigit() }.take(16).uppercase().chunked(4).joinToString(" ")
