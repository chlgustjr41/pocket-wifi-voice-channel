package dev.wifivc.app.host

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.engine.MusicFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The folders that the host has chosen in the system's folder picker. */
@Singleton
class MusicFolders @Inject constructor(@ApplicationContext private val context: Context) {
    private val content = context.contentResolver

    /** Android forgets the permission at the next start without this. */
    fun keep(folder: Uri) = content.takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun forget(folder: Uri) {
        if (content.persistedUriPermissions.any { it.uri == folder }) {
            content.releasePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** The name to show, for example "Music". */
    fun name(folder: Uri): String = DocumentsContract.getTreeDocumentId(folder).substringAfterLast(':').substringAfterLast('/').ifEmpty { "/" }

    suspend fun files(folders: List<String>): List<MusicFile> = withContext(Dispatchers.IO) {
        folders.map { it.toUri() }.flatMap { tree ->
            buildList { collect(tree, DocumentsContract.getTreeDocumentId(tree), 0, this) }
        }
    }

    private fun collect(tree: Uri, folderId: String, depth: Int, found: MutableList<MusicFile>) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
        try {
            content.query(children, COLUMNS, null, null, null)?.use { rows ->
                while (rows.moveToNext()) {
                    val id = rows.getString(0)
                    val name = rows.getString(1).orEmpty()
                    val type = rows.getString(2).orEmpty()
                    if (type == Document.MIME_TYPE_DIR) {
                        if (depth < MAX_DEPTH) collect(tree, id, depth + 1, found)
                    } else if (type.startsWith("audio/") || name.substringAfterLast('.').lowercase() in SOUND_FILES) {
                        val location = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                        found += MusicFile(location, name, rows.getLong(3).toULong(), rows.getLong(4))
                    }
                }
            }
        } catch (e: SecurityException) {
            Log.w("MusicFolders", "the permission for a folder is gone", e)
        } catch (e: IllegalArgumentException) {
            Log.w("MusicFolders", "a folder does not exist any more", e)
        }
    }

    private companion object {
        const val MAX_DEPTH = 8
        val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
        val SOUND_FILES = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")
    }
}
