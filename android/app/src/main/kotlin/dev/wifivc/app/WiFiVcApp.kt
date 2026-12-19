package dev.wifivc.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dev.wifivc.app.router.RouterControl
import javax.inject.Inject

@HiltAndroidApp
class WiFiVcApp : Application() {
    @Inject lateinit var router: RouterControl

    override fun onCreate() {
        super.onCreate()
        router.followHost()
    }
}
