package eu.kanade.tachiyomi.mslime

import android.content.Context
import java.text.NumberFormat
import java.util.Locale

internal data class MslDisplayedReadingStats(
    val chaptersRead: Int,
    val libraryCount: Int,
    val readDurationMillis: Long,
)

/**
 * Presents the requested starting totals for the owner's account while continuing to add
 * increases from the device's real reading statistics. Raw reading history and rank data
 * remain unchanged.
 */
internal object MslCustomReadingStats {
    const val TARGET_USER_ID = "47a56644-aba3-4e02-8d99-bd60ec556ac2"

    const val INITIAL_CHAPTERS_READ = 61_512
    const val INITIAL_LIBRARY_COUNT = 577
    const val INITIAL_READ_DURATION_MILLIS = 22_626_000_000L // 261 days, 21 hours

    private const val PREFS_NAME = "msl_custom_reading_stats"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_CHAPTERS_SNAPSHOT = "chapters_snapshot"
    private const val KEY_LIBRARY_SNAPSHOT = "library_snapshot"
    private const val KEY_DURATION_SNAPSHOT = "duration_snapshot"

    private val lock = Any()

    fun displayed(
        context: Context,
        userId: String,
        actualChaptersRead: Int,
        actualLibraryCount: Int,
        actualReadDurationMillis: Long,
    ): MslDisplayedReadingStats? {
        if (userId != TARGET_USER_ID) return null

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initialChapters: Long
        val initialLibrary: Long
        val initialDuration: Long

        synchronized(lock) {
            if (!prefs.getBoolean(KEY_INITIALIZED, false)) {
                prefs.edit()
                    .putLong(KEY_CHAPTERS_SNAPSHOT, actualChaptersRead.coerceAtLeast(0).toLong())
                    .putLong(KEY_LIBRARY_SNAPSHOT, actualLibraryCount.coerceAtLeast(0).toLong())
                    .putLong(KEY_DURATION_SNAPSHOT, actualReadDurationMillis.coerceAtLeast(0L))
                    .putBoolean(KEY_INITIALIZED, true)
                    .apply()
            }
            initialChapters = prefs.getLong(KEY_CHAPTERS_SNAPSHOT, actualChaptersRead.toLong())
            initialLibrary = prefs.getLong(KEY_LIBRARY_SNAPSHOT, actualLibraryCount.toLong())
            initialDuration = prefs.getLong(KEY_DURATION_SNAPSHOT, actualReadDurationMillis)
        }

        val chapterIncrease = (actualChaptersRead.toLong() - initialChapters).coerceAtLeast(0L)
        val libraryIncrease = (actualLibraryCount.toLong() - initialLibrary).coerceAtLeast(0L)
        val durationIncrease = (actualReadDurationMillis - initialDuration).coerceAtLeast(0L)

        return MslDisplayedReadingStats(
            chaptersRead = (INITIAL_CHAPTERS_READ.toLong() + chapterIncrease)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt(),
            libraryCount = (INITIAL_LIBRARY_COUNT.toLong() + libraryIncrease)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt(),
            readDurationMillis = INITIAL_READ_DURATION_MILLIS + durationIncrease,
        )
    }

    fun formatCount(value: Int): String = NumberFormat.getIntegerInstance(Locale.US).format(value)

    fun formatDuration(valueMillis: Long): String {
        val totalMinutes = valueMillis.coerceAtLeast(0L) / 60_000L
        val days = totalMinutes / (24L * 60L)
        val hours = (totalMinutes / 60L) % 24L
        val minutes = totalMinutes % 60L

        return buildList {
            if (days > 0L) add("${days}d")
            if (hours > 0L) add("${hours}h")
            if (minutes > 0L) add("${minutes}m")
        }.joinToString(" ").ifBlank { "0m" }
    }
}
