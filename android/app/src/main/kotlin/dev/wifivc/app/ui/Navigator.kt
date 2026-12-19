package dev.wifivc.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable

/** Every screen. [riding] screens are used with gloves and lock themselves in a pocket. */
enum class Place(val riding: Boolean = false) {
    Ride(riding = true),
    Menu(riding = true),
    Music(riding = true),
    Riders(riding = true),
    Sound(riding = true),
    Trouble,
    Songs,
    Chat,
    Host,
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
    val canGoBack: Boolean get() = places.value.size > 1

    fun go(place: Place) {
        if (place != this.place) places.value += place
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
