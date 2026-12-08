package xyz.amasuda.ws

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executor
import kotlin.math.abs

/**
 * Rules for page snapshots: a picture of the visible part of a page, shown while the page loads again after
 * Android ended the app (or the page's renderer) in the background.
 */
object PageSnapshots {
    const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
    const val MAX_FILES = 20

    /** Allowed width difference, so a slightly different sidebar or bar still uses the picture. */
    private const val WIDTH_TOLERANCE = 0.02

    /** Allowed height difference; the picture is pinned to the top, so the bottom matters less. */
    private const val HEIGHT_TOLERANCE = 0.1

    /** A file-name-safe key for [url], or null for URLs that are never snapshotted. */
    fun keyFor(url: String): String? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        return MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** Whether a snapshot saved at [savedAt] is recent enough to show at [now]. */
    fun isFresh(savedAt: Long, now: Long): Boolean = now - savedAt in 0..MAX_AGE_MS

    /** Whether a [width] x [height] picture can stand in for a page drawn at [viewWidth] x [viewHeight]. */
    fun fits(width: Int, height: Int, viewWidth: Int, viewHeight: Int): Boolean {
        if (width <= 0 || height <= 0 || viewWidth <= 0 || viewHeight <= 0) return false
        return abs(width - viewWidth) <= viewWidth * WIDTH_TOLERANCE && abs(height - viewHeight) <= viewHeight * HEIGHT_TOLERANCE
    }

    /** The files to delete so that only fresh ones remain, at most [MAX_FILES] of the newest. */
    fun <T> expired(files: List<T>, now: Long, savedAt: (T) -> Long): List<T> {
        val (fresh, old) = files.partition { isFresh(savedAt(it), now) }
        return old + fresh.sortedByDescending(savedAt).drop(MAX_FILES)
    }
}

/**
 * Page snapshots kept in the cache directory, one JPEG per URL (see [PageSnapshots.keyFor]). Writes run on
 * [io] so leaving the app is not slowed down by compressing.
 */
class PageSnapshotStore(context: Context, private val io: Executor) {
    private val dir = File(context.cacheDir, "snapshots")

    /** The snapshot of [url], or null when there is none, it is too old or it cannot be read. */
    fun load(url: String, now: Long): Bitmap? {
        val key = PageSnapshots.keyFor(url) ?: return null
        val file = File(dir, "$key.jpg")
        if (!file.isFile) return null
        val bitmap = if (PageSnapshots.isFresh(file.lastModified(), now)) BitmapFactory.decodeFile(file.path) else null
        if (bitmap == null) file.delete()
        return bitmap
    }

    /** Stores [bitmap] as the snapshot of [url] and drops old ones; [bitmap] is recycled afterwards. */
    fun save(url: String, bitmap: Bitmap, now: Long) {
        val key = PageSnapshots.keyFor(url) ?: return bitmap.recycle()
        io.execute {
            // The cache may be cleared at any time; the page then simply loads without a snapshot.
            runCatching {
                dir.mkdirs()
                // Written aside and renamed, so a process killed mid-write never leaves a broken snapshot.
                val tmp = File(dir, "$key.tmp")
                tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
                val file = File(dir, "$key.jpg")
                tmp.renameTo(file)
                // Stamped with the capture time, not the (later) write time, so the age check below keeps it.
                file.setLastModified(now)
                val files = dir.listFiles { f -> f.name.endsWith(".jpg") }.orEmpty().toList()
                PageSnapshots.expired(files, now) { it.lastModified() }.forEach { it.delete() }
            }
            bitmap.recycle()
        }
    }

    private companion object {
        const val QUALITY = 80
    }
}
