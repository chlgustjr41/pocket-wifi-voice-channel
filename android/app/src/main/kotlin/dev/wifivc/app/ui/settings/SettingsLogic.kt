package dev.wifivc.app.ui.settings

import dev.wifivc.app.settings.Alerts
import dev.wifivc.app.settings.TalkChoice

internal const val METER_MIN_DB = -80f
internal const val METER_MAX_DB = 0f
internal const val THRESHOLD_MIN_DB = -60
internal const val THRESHOLD_MAX_DB = -10
internal const val THRESHOLD_STEP_DB = 3
internal const val WEAK_MIN_DBM = -90
internal const val WEAK_MAX_DBM = -50
internal const val EDGE_MIN_DBM = -100

/** How far the bar of the level meter is filled, from 0 to 1. */
internal fun meterShare(db: Float): Float = ((db - METER_MIN_DB) / (METER_MAX_DB - METER_MIN_DB)).coerceIn(0f, 1f)

internal fun TalkChoice.moveThreshold(steps: Int): TalkChoice =
    copy(thresholdDb = (thresholdDb + steps * THRESHOLD_STEP_DB).coerceIn(THRESHOLD_MIN_DB, THRESHOLD_MAX_DB))

internal fun TalkChoice.normalPreset(): TalkChoice = copy(thresholdDb = TalkChoice.NORMAL_DB, holdMs = TalkChoice.NORMAL_HOLD_MS)

/** For riding: wind must not open the microphone. */
internal fun TalkChoice.windPreset(): TalkChoice = copy(thresholdDb = TalkChoice.WIND_DB, holdMs = TalkChoice.WIND_HOLD_MS)

internal val TalkChoice.isNormalPreset: Boolean get() = thresholdDb == TalkChoice.NORMAL_DB && holdMs == TalkChoice.NORMAL_HOLD_MS

internal val TalkChoice.isWindPreset: Boolean get() = thresholdDb == TalkChoice.WIND_DB && holdMs == TalkChoice.WIND_HOLD_MS

/** The edge limit always stays below the weak limit. */
internal fun Alerts.withWeak(dbm: Int): Alerts {
    val weak = dbm.coerceIn(WEAK_MIN_DBM, WEAK_MAX_DBM)
    return copy(weakDbm = weak, edgeDbm = edgeDbm.coerceAtMost(weak - 1))
}

internal fun Alerts.withEdge(dbm: Int): Alerts = copy(edgeDbm = dbm.coerceIn(EDGE_MIN_DBM, weakDbm - 1))
