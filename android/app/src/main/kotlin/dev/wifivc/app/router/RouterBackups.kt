package dev.wifivc.app.router

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.Problem
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class RouterBackup(val file: String, val time: Long)

/** All settings of the router as files. They hold passwords, so no other app can see them. */
class RouterBackups @Inject constructor(@ApplicationContext context: Context) {
    private val folder = File(context.filesDir, "router")

    suspend fun all(): List<RouterBackup> = withContext(Dispatchers.IO) {
        folder.listFiles { file -> file.name.endsWith(ENDING) }.orEmpty()
            .map { RouterBackup(it.name, it.lastModified()) }
            .sortedByDescending { it.time }
    }

    suspend fun save(content: ByteArray): AppResult<Unit> = attempt {
        folder.mkdirs()
        val name = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        File(folder, name + ENDING).writeBytes(content)
    }

    suspend fun read(backup: RouterBackup): AppResult<ByteArray> = attempt { File(folder, backup.file).readBytes() }

    private suspend fun <T> attempt(work: () -> T): AppResult<T> = withContext(Dispatchers.IO) {
        try {
            AppResult.Done(work())
        } catch (e: IOException) {
            AppResult.Failed(Problem.Other(e.message.orEmpty()))
        }
    }

    private companion object {
        const val ENDING = ".tar.gz"
    }
}
