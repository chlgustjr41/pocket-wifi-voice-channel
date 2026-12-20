package dev.wifivc.app

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import dev.wifivc.app.audio.MusicApp
import dev.wifivc.app.service.TalkKeys
import dev.wifivc.app.ui.AppRoot
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var keys: TalkKeys
    @Inject lateinit var musicApp: MusicApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppRoot() }
    }

    override fun onResume() {
        super.onResume()
        // The host may come back from the settings of the phone.
        musicApp.refreshAccess()
    }

    @SuppressLint("RestrictedApi") // Meant for everybody, only the library marks its own version.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = keys.onKey(event) || super.dispatchKeyEvent(event)
}
