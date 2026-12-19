package dev.wifivc.app.core

import android.util.Log
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Lives as long as the app. */
@Qualifier
annotation class AppScope

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    @AppScope
    fun appScope(): CoroutineScope {
        // A side job that fails must not end the voice channel.
        val failed = CoroutineExceptionHandler { _, e -> Log.e("AppScope", "a job has failed", e) }
        return CoroutineScope(SupervisorJob() + Dispatchers.Default + failed)
    }
}
