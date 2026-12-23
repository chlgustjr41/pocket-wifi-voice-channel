package dev.wifivc.app.settings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.core.AppScope
import dev.wifivc.engine.model.Race
import dev.wifivc.engine.model.RaceResult
import dev.wifivc.engine.model.RaceTry
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** A leaderboard that the rider keeps on this phone. */
@Serializable
data class SavedBoard(
    /** When the race began. */
    val id: Long,
    val title: String,
    val slope: String? = null,
    val metres: Int? = null,
    val ranking: List<SavedBest> = emptyList(),
    val tries: List<SavedTry> = emptyList(),
)

@Serializable
data class SavedBest(val name: String, val ms: Long, val runs: Int, val kmh: Int? = null)

@Serializable
data class SavedTry(val name: String, val ms: Long, val at: Long, val kmh: Int? = null)

internal fun Race.saved(title: String) = SavedBoard(
    id.toLong(),
    title,
    slope,
    courseM?.toInt(),
    ranking.map { SavedBest(it.name, it.bestMs.toLong(), it.runs.toInt(), it.kmh?.toInt()) },
    tries.map { SavedTry(it.name, it.ms.toLong(), it.at.toLong(), it.kmh?.toInt()) },
)

internal fun SavedBoard.race() = Race(
    id.toULong(),
    slope,
    metres?.toUInt(),
    ranking.map { RaceResult(it.name, it.ms.toULong(), it.runs.toUInt(), it.kmh?.toUInt()) },
    tries.map { RaceTry(it.name, it.ms.toULong(), it.kmh?.toUInt(), it.at.toULong()) },
)

/** The newest first. The same race saved again takes the place of the old copy. */
internal fun List<SavedBoard>.with(board: SavedBoard): List<SavedBoard> = (filter { it.id != board.id } + board).sortedByDescending { it.id }

@Singleton
class BoardStore @Inject constructor(@ApplicationContext context: Context, @AppScope scope: CoroutineScope) {
    private val store = jsonStore(context, scope, "boards.json", ListSerializer(SavedBoard.serializer()), emptyList())

    val boards: Flow<List<SavedBoard>> = store.data

    suspend fun save(board: SavedBoard) {
        store.updateData { it.with(board) }
    }

    suspend fun delete(id: Long) {
        store.updateData { all -> all.filter { it.id != id } }
    }
}
