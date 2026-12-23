package dev.wifivc.app.slope

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.core.AppScope
import dev.wifivc.app.settings.jsonStore
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What the host has changed. Everything else comes from the files in the app, so a new version can make it better. */
@Serializable
internal data class ResortChanges(
    /** The resort of this trip. */
    val chosen: String? = null,
    /** Own resorts, and whole copies of those from the app that were changed. */
    val saved: List<Resort> = emptyList(),
    /** Resorts from the app that the host does not want. */
    val removed: Set<String> = emptySet(),
)

/** Everything that the app knows about slopes. */
data class Resorts(
    val all: List<Resort> = emptyList(),
    val chosen: Resort? = null,
    /** Came with the app and is not as it came any more. */
    val changed: Set<String> = emptySet(),
    /** Came with the app and is deleted. */
    val hasRemoved: Boolean = false,
    /** For each resort the ids of the runs that the host has added. */
    val ownRuns: Map<String, Set<String>> = emptyMap(),
)

internal fun ResortChanges.over(builtIn: List<Resort>): Resorts {
    val own = saved.associateBy { it.id }
    val files = builtIn.associateBy { it.id }
    val ids = files.keys
    val all = builtIn.filter { it.id !in removed || it.id in own }.map { own[it.id]?.copy(picture = it.picture) ?: it } + saved.filter { it.id !in ids }
    return Resorts(
        all.sortedBy { it.name.lowercase() },
        all.firstOrNull { it.id == chosen },
        changed = ids.filter { it in own }.toSet(),
        hasRemoved = removed.any { it in ids },
        ownRuns = own.mapValues { (id, resort) -> resort.runs.map { it.id }.toSet() - files[id]?.runs.orEmpty().map { it.id }.toSet() },
    )
}

/** The resorts and their runs: those in the app, with the changes of the host over them. */
@Singleton
class ResortStore @Inject constructor(@ApplicationContext private val context: Context, @AppScope scope: CoroutineScope) {
    private val store = jsonStore(context, scope, "resorts.json", ResortChanges.serializer(), ResortChanges())
    private val json = Json { ignoreUnknownKeys = true }
    private val builtIn by lazy { read() }

    val resorts: Flow<Resorts> = combine(store.data, flow { emit(builtIn) }.flowOn(Dispatchers.IO)) { changes, files -> changes.over(files) }

    suspend fun now(): Resorts = resorts.first()

    suspend fun choose(id: String?) {
        store.updateData { it.copy(chosen = id) }
    }

    suspend fun save(resort: Resort) {
        store.updateData { all -> all.copy(saved = all.saved.filter { it.id != resort.id } + resort) }
    }

    /** Changes the resort as it is now, so two quick changes do not lose one. */
    suspend fun change(id: String, update: (Resort) -> Resort) {
        val files = builtIn
        store.updateData { all ->
            val now = all.over(files).all.firstOrNull { it.id == id } ?: return@updateData all
            all.copy(saved = all.saved.filter { it.id != id } + update(now))
        }
    }

    suspend fun remove(id: String) {
        val isBuiltIn = builtIn.any { it.id == id }
        store.updateData { all ->
            all.copy(
                chosen = all.chosen.takeIf { it != id },
                saved = all.saved.filter { it.id != id },
                removed = if (isBuiltIn) all.removed + id else all.removed,
            )
        }
    }

    /** As it came with the app. */
    suspend fun restore(id: String) {
        store.updateData { all -> all.copy(saved = all.saved.filter { it.id != id }) }
    }

    suspend fun restoreRemoved() {
        store.updateData { it.copy(removed = emptySet()) }
    }

    private fun read(): List<Resort> = context.assets.list(FOLDER).orEmpty().filter { it.endsWith(".json") }.mapNotNull { file ->
        try {
            json.decodeFromString<Resort>(context.assets.open("$FOLDER/$file").use { it.readBytes().decodeToString() })
        } catch (e: IOException) {
            null.also { Log.e(TAG, "cannot read $file", e) }
        } catch (e: SerializationException) {
            null.also { Log.e(TAG, "cannot understand $file", e) }
        }
    }

    private companion object {
        const val TAG = "ResortStore"
        const val FOLDER = "resorts"
    }
}
