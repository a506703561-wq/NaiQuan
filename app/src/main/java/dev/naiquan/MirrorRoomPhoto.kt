package dev.naiquan

import android.content.ContentResolver
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A temporary, single-document grant. Never retain the URI or copy the original to storage. */
internal object MirrorRoomPhoto {
    fun intent() = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "image/*"
        putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Decode on the studio worker. ImageDecoder applies orientation before the square crop.
     * Cap both dimensions so a panorama cannot force a full-resolution intermediate bitmap. */
    fun decode(resolver: ContentResolver, uri: Uri): Bitmap {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT && !uri.authority.isNullOrBlank())
        val source = ImageDecoder.createSource(resolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            require(width > 0 && height > 0 && info.mimeType.startsWith("image/"))
            val scale = minOf(1.0, 1080.0 / min(width, height), 2880.0 / max(width, height))
            val w = (width * scale).roundToInt().coerceAtLeast(1)
            val h = (height * scale).roundToInt().coerceAtLeast(1)
            val side = min(w, h)
            val left = (w - side) / 2
            val top = (h - side) / 2
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            decoder.setTargetSize(w, h)
            decoder.setCrop(Rect(left, top, left + side, top + side))
        }
    }
}
