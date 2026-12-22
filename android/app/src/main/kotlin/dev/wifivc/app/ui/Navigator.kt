package dev.wifivc.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/** Every screen. [riding] screens are used with gloves and lock themselves in a pocket. A [tab] is one touch away from everywhere. */
enum class Place(val riding: Boolean = false, val tab: Boolean = false) {
    Ride(riding = true, tab = true),
    Menu(riding = true, tab = true),
    Music(riding = true, tab = true),
    Riders(riding = true),
    Sound(riding = true),
    Trouble,
    Songs,
    Chat(tab = true),
    Host(tab = true),
    Router,
    Server,
    Settings,
    Diagnostics,
    Setup,
}

/** The way back is always the screen before. */
@Stable
class Navigator(private val places: MutableState<List<Place>>) {
    val place: Place get() = places.value.last()
    /** The tab that the rider came from. */
    val tab: Place get() = places.value.lastOrNull { it.tab } ?: Place.Ride

    /** Whose volume the riders screen opens first. Null shows the list. */
    var rider by mutableStateOf<String?>(null)
        private set

    val canGoBack: Boolean get() = places.value.size > 1

    fun go(place: Place) {
        rider = null
        if (place != this.place) places.value += place
    }

    /** Straight to the volume of one rider. */
    fun openRider(id: String) {
        go(Place.Riders)
        rider = id
    }

    /** Another tab, or the first page of this one. The way back is home. */
    fun switchTo(tab: Place) {
        places.value = listOf(Place.Ride, tab).distinct()
    }

    fun back() {
        if (canGoBack) places.value = places.value.dropLast(1)
    }

    /** Home, from wherever it is. */
    fun ride() {
        places.value = listOf(Place.Ride)
    }
}

@Composable
fun rememberNavigator(start: Place): Navigator {
    val places = rememberSaveable { mutableStateOf(listOf(start)) }
    return remember { Navigator(places) }
}
