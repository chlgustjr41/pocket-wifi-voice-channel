package dev.wifivc.app.core

import dev.wifivc.engine.RoomException
import dev.wifivc.engine.model.ErrorCode
import dev.wifivc.engine.router.Field

/** The result of something that can go wrong. No layer throws at another one. */
sealed interface AppResult<out T> {
    data class Done<T>(val value: T) : AppResult<T>
    data class Failed(val problem: Problem) : AppResult<Nothing>
}

/** What the screens can explain. */
sealed interface Problem {
    data object NoHub : Problem
    data object NoWifi : Problem
    data object NoAnswer : Problem
    data class Refused(val code: ErrorCode) : Problem
    data object NoRouter : Problem
    data object RouterPassword : Problem

    /** [seen] is the key that the router shows now. */
    data class RouterKey(val seen: String) : Problem
    data class RouterValue(val field: Field) : Problem

    /** A technical reason, shown as it is. */
    data class Other(val reason: String) : Problem
}

fun RoomException.toProblem(): Problem = when (this) {
    is RoomException.NoHub -> Problem.NoHub
    is RoomException.Unreachable -> Problem.NoAnswer
    is RoomException.Refused -> Problem.Refused(code)
    is RoomException.Failed -> Problem.Other(reason)
}

/** Runs an engine call and turns its exceptions into a value. */
inline fun <T> result(block: () -> T): AppResult<T> = try {
    AppResult.Done(block())
} catch (e: RoomException) {
    AppResult.Failed(e.toProblem())
}

inline fun <T> AppResult<T>.onFailure(action: (Problem) -> Unit): AppResult<T> {
    if (this is AppResult.Failed) action(problem)
    return this
}
