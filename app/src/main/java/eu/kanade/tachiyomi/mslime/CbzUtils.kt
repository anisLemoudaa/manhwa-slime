package eu.kanade.tachiyomi.mslime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** Pure helpers for CBZ (zip of images) validation and ordering. No Android dependencies so they unit-test on the JVM. */
object CbzNames {
    const val MAX_PAGES = 2000
    const val MAX_ENTRY_BYTES = 30L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 600L * 1024 * 1024

    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif")
    private val ignorableNames = setOf("comicinfo.xml", "thumbs.db", ".ds_store", "desktop.ini")

    private fun baseName(path: String) = path.substringAfterLast('/').substringAfterLast('\\').lowercase(Locale.ROOT)

    fun isDirectory(path: String) = path.endsWith("/") || path.endsWith("\\")

    fun isIgnorable(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return normalized.startsWith("__MACOSX/") || normalized.contains("/__MACOSX/") ||
            baseName(path) in ignorableNames || baseName(path).startsWith("._")
    }

    fun isImage(path: String): Boolean {
        if (isDirectory(path) || isIgnorable(path)) return false
        return baseName(path).substringAfterLast('.', "") in imageExtensions
    }

    /** Natural order: "2.jpg" before "10.jpg", case-insensitive, directory-aware. */
    val naturalOrder: Comparator<String> = Comparator { a, b -> compareNatural(a.lowercase(Locale.ROOT), b.lowercase(Locale.ROOT)) }

    private fun compareNatural(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var ei = i
                while (ei < a.length && a[ei].isDigit()) ei++
                var ej = j
                while (ej < b.length && b[ej].isDigit()) ej++
                val na = a.substring(i, ei).trimStart('0')
                val nb = b.substring(j, ej).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val cmp = na.compareTo(nb)
                if (cmp != 0) return cmp
                i = ei
                j = ej
            } else {
                if (ca != cb) return ca - cb
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }

    /** Returns the ordered image entries, or null with a reason if the archive is not a clean image-only CBZ. */
    fun validate(entryNames: List<String>): Pair<List<String>, String?> {
        val files = entryNames.filterNot { isDirectory(it) || isIgnorable(it) }
        val images = files.filter(::isImage)
        if (images.isEmpty()) return emptyList<String>() to "الملف لا يحتوي صوراً"
        if (files.size != images.size) return emptyList<String>() to "الملف يحتوي ملفات غير صور"
        if (images.size > MAX_PAGES) return emptyList<String>() to "عدد الصفحات يتجاوز $MAX_PAGES"
        return images.sortedWith(naturalOrder) to null
    }
}

object CbzInspector {
    data class Info(val pageCount: Int, val sizeBytes: Long)

    /** Streams the archive once to validate it and count pages. Guards against oversized or bomb-like entries. */
    fun inspect(stream: InputStream, sizeBytes: Long): Result<Info> = runCatching {
        val names = mutableListOf<String>()
        var total = 0L
        ZipInputStream(stream.buffered()).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            val buffer = ByteArray(16 * 1024)
            while (entry != null) {
                if (!CbzNames.isDirectory(entry.name)) {
                    names += entry.name
                    var entryBytes = 0L
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        entryBytes += read
                        total += read
                        if (entryBytes > CbzNames.MAX_ENTRY_BYTES) error("إحدى الصفحات أكبر من 30 ميجابايت")
                        if (total > CbzNames.MAX_TOTAL_BYTES) error("حجم الصفحات بعد الفك كبير جداً")
                    }
                }
                if (names.size > CbzNames.MAX_PAGES + 20) error("عدد الملفات داخل الأرشيف كبير جداً")
                entry = zip.nextEntry
            }
        }
        val (pages, problem) = CbzNames.validate(names)
        if (problem != null) error(problem)
        Info(pages.size, sizeBytes)
    }
}

/** Random-access reader over a downloaded CBZ file. Decodes pages lazily with down-sampling and a small LRU cache. */
class CbzBook private constructor(private val zip: ZipFile, val pages: List<String>) : AutoCloseable {
    private val cache = object : LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    val pageCount: Int get() = pages.size

    /** Width/height ratio from the image header only (no pixel decode). */
    fun aspectRatio(index: Int): Float {
        val entry = zip.getEntry(pages.getOrNull(index) ?: return 0.7f) ?: return 0.7f
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) }
        return if (options.outWidth > 0 && options.outHeight > 0) options.outWidth.toFloat() / options.outHeight else 0.7f
    }

    fun decode(index: Int, targetWidth: Int): Bitmap? {
        cache.get(index)?.let { return it }
        val entry = zip.getEntry(pages.getOrNull(index) ?: return null) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetWidth.coerceAtLeast(1)) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        cache.put(index, bitmap)
        return bitmap
    }

    override fun close() {
        cache.evictAll()
        runCatching { zip.close() }
    }

    companion object {
        fun open(file: File): CbzBook? = runCatching {
            val zip = ZipFile(file)
            val names = zip.entries().asSequence().map { it.name }.toList()
            val (pages, problem) = CbzNames.validate(names)
            if (problem != null) {
                zip.close()
                return null
            }
            CbzBook(zip, pages)
        }.getOrNull()
    }
}
