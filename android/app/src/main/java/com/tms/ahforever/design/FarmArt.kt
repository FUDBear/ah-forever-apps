package com.tms.ahforever.design

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The farms' pictures: the wide one behind a farm's row and the landscape across the top of its page.
 *
 * They are not packed into the app. Each is downloaded the first time it is shown and kept on the phone under
 * its file name, so it is fetched once. Whatever asked for a picture is redrawn when it arrives. To change a
 * picture, publish it under a new name: a name that is already on the phone isn't fetched again.
 */
object FarmArt {
    private val images = mutableStateMapOf<String, ImageBitmap>()
    private val asked = HashSet<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** File names come from the server; only plain ones can name a file on the phone or a page on the site. */
    fun isSafe(name: String): Boolean =
        name.length in 1..80 && name.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }

    /**
     * The picture with this file name (no extension), or null until it has been read or downloaded.
     * [folder] is where the pictures are downloaded from, ending in a slash. Call from the main thread.
     */
    fun image(context: Context, name: String?, folder: String?): ImageBitmap? {
        if (name == null || !isSafe(name)) return null
        images[name]?.let { return it }
        if (!asked.add(name)) return null
        val file = File(File(context.noBackupFilesDir, "FarmArt"), "$name.webp")
        scope.launch {
            val picture = runCatching { read(file) ?: folder?.let { download("$it$name.webp", file) } }.getOrNull()
            withContext(Dispatchers.Main) {
                if (picture != null) images[name] = picture else asked.remove(name)   // asked for again the next time it is shown
            }
        }
        return null
    }

    private fun read(file: File): ImageBitmap? =
        if (file.isFile) BitmapFactory.decodeFile(file.path)?.asImageBitmap() else null

    private fun download(address: String, file: File): ImageBitmap? {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
        }
        try {
            if (connection.responseCode != 200) return null
            val bytes = connection.inputStream.use { it.readBytes() }
            val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() ?: return null
            file.parentFile?.mkdirs()
            val draft = File(file.path + ".new")
            draft.writeBytes(bytes)
            if (!draft.renameTo(file)) draft.delete()
            return picture
        } finally {
            connection.disconnect()
        }
    }
}
