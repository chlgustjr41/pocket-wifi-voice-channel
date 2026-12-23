package dev.wifivc.app.settings

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.core.AppScope
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/** Keeps one value as a JSON file. A damaged file gives the default again. */
internal fun <T> jsonStore(context: Context, scope: CoroutineScope, file: String, kind: KSerializer<T>, default: T): DataStore<T> =
    DataStoreFactory.create(
        serializer = object : Serializer<T> {
            override val defaultValue = default

            override suspend fun readFrom(input: InputStream): T = try {
                json.decodeFromString(kind, input.readBytes().decodeToString())
            } catch (e: SerializationException) {
                throw CorruptionException("cannot read $file", e)
            }

            override suspend fun writeTo(t: T, output: OutputStream) = output.write(json.encodeToString(kind, t).encodeToByteArray())
        },
        corruptionHandler = ReplaceFileCorruptionHandler { default },
        scope = scope,
        produceFile = { context.dataStoreFile(file) },
    )

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext context: Context, @AppScope scope: CoroutineScope) {
    private val store = jsonStore(context, scope, "settings.json", AppSettings.serializer(), AppSettings())

    val settings: Flow<AppSettings> = store.data.map { it.upgraded() }

    suspend fun now(): AppSettings = settings.first()

    suspend fun change(update: (AppSettings) -> AppSettings): AppSettings = store.updateData { update(it.upgraded()) }

    suspend fun changeServer(id: String, update: (Server) -> Server) {
        change { all -> all.copy(servers = all.servers.map { if (it.id == id) update(it) else it }) }
    }
}
