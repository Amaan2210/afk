package io.github.amaankhan63.afk.data.uploads

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/** A file picked on the phone: its name and size in bytes. */
data class PickedFile(val name: String, val size: Long)

/** Reads files picked on the phone, by their content URI as a string. */
interface PickedFiles {
    /** [uri]'s name and size; null when either cannot be read. */
    fun describe(uri: String): PickedFile?

    /** [uri]'s bytes; null when it cannot be opened. */
    fun open(uri: String): InputStream?
}

/** [PickedFiles] through the app's content resolver. */
@Singleton
class ContentResolverFiles @Inject constructor(
    @ApplicationContext private val context: Context
) : PickedFiles {
    override fun describe(uri: String): PickedFile? = runCatching {
        val projection = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        context.contentResolver.query(Uri.parse(uri), projection, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val name = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val size = c.getColumnIndex(OpenableColumns.SIZE)
            if (name < 0 || size < 0 || c.isNull(size)) return@use null
            PickedFile(c.getString(name) ?: "file", c.getLong(size))
        }
    }.getOrNull()

    override fun open(uri: String): InputStream? =
        runCatching { context.contentResolver.openInputStream(Uri.parse(uri)) }.getOrNull()
}
