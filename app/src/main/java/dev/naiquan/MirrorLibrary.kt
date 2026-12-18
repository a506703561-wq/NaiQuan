package dev.naiquan

import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.BaseColumns
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Size

data class MirrorWork(val uri: Uri, val name: String, val mime: String, val created: Long)

/** Only enumerate the game's own published items. Never scan the user's entire gallery. */
internal class MirrorLibrary(private val app: Context) {
    private val resolver = app.contentResolver
    private val photos = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    private val movies = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    private val picturePath = Environment.DIRECTORY_PICTURES + "/奶拳/"
    private val moviePath = Environment.DIRECTORY_MOVIES + "/奶拳/"

    fun works(): List<MirrorWork> {
        val all = ArrayList<MirrorWork>()
        val fields = arrayOf(BaseColumns._ID, MediaColumns.DISPLAY_NAME, MediaColumns.MIME_TYPE,
            MediaColumns.DATE_ADDED)
        val where = "${MediaColumns.OWNER_PACKAGE_NAME}=? AND ${MediaColumns.RELATIVE_PATH}=? " +
            "AND ${MediaColumns.IS_PENDING}=0"
        for (collection in listOf(photos, movies)) {
            val path = if (collection == movies) moviePath else picturePath
            checkNotNull(resolver.query(collection, fields, where, arrayOf(app.packageName, path), null)).use { rows ->
                while (rows.moveToNext()) {
                    val name = rows.getString(1) ?: continue
                    if (!name.startsWith("NaiQuan_")) continue
                    all += MirrorWork(ContentUris.withAppendedId(collection, rows.getLong(0)), name,
                        rows.getString(2) ?: continue, rows.getLong(3) * 1000L)
                }
            }
        }
        return all.sortedWith(compareByDescending<MirrorWork> { it.created }.thenByDescending { it.name })
    }

    fun delete(work: MirrorWork) {
        check(resolver.delete(work.uri, null, null) == 1)
    }

    fun thumbnail(work: MirrorWork): Bitmap = resolver.loadThumbnail(work.uri, Size(320, 320), null)

    /** The chooser only appears on a deliberate tap. No recipient is preselected. */
    fun open(work: MirrorWork, share: Boolean) {
        val intent = if (share) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = work.mime
                putExtra(Intent.EXTRA_STREAM, work.uri)
                clipData = ClipData.newUri(resolver, work.name, work.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Intent.createChooser(send, "分享奶镜作品")
        } else Intent(Intent.ACTION_VIEW).setDataAndType(work.uri, work.mime)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(intent)
    }

    /** Encode into one pending item. Publication is the commit point, even on a retry. */
    fun publish(kind: Int, webm: Boolean, write: (Uri) -> Unit) {
        val movie = kind == MIRROR_VIDEO
        require(!webm || movie)
        val ext = when (kind) {
            MIRROR_PHOTO -> "png"
            MIRROR_LOOP -> "gif"
            else -> if (webm) "webm" else "mp4"
        }
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, "NaiQuan_${System.currentTimeMillis()}.$ext")
            put(MediaColumns.MIME_TYPE, if (movie) "video/$ext" else "image/$ext")
            put(MediaColumns.RELATIVE_PATH, if (movie) moviePath else picturePath)
            put(MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(if (movie) movies else photos, values))
        var published = false
        try {
            write(uri)
            val done = ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }
            check(resolver.update(uri, done, null, null) == 1)
            published = true
        } finally {
            if (!published) runCatching { resolver.delete(uri, null, null) }
        }
    }
}
