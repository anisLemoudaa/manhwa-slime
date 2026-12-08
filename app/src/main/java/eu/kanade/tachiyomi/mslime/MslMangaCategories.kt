package eu.kanade.tachiyomi.mslime

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

/** A unified, app-wide manga category. [aliases] are the names sources commonly use for it (Arabic and English). */
data class MslMangaCategory(val key: String, val label: String, val aliases: List<String>)

/**
 * Unified manga categories. A category is applied to a source only when that source really exposes a matching
 * genre filter; sources without it are skipped instead of guessing.
 */
object MslMangaCategories {
    val all: List<MslMangaCategory> = listOf(
        MslMangaCategory("action", "أكشن", listOf("action", "أكشن", "اكشن", "حركة")),
        MslMangaCategory("adventure", "مغامرة", listOf("adventure", "مغامرة", "مغامرات")),
        MslMangaCategory("fantasy", "فانتازيا", listOf("fantasy", "فانتازيا", "فنتازيا", "خيال")),
        MslMangaCategory("romance", "رومانسي", listOf("romance", "رومانسي", "رومانسية", "رومانس")),
        MslMangaCategory("drama", "دراما", listOf("drama", "دراما")),
        MslMangaCategory("comedy", "كوميديا", listOf("comedy", "كوميديا", "كوميدي", "كوميدية")),
        MslMangaCategory("martial_arts", "فنون قتالية", listOf("martial arts", "martial-arts", "فنون قتالية", "فنون القتال")),
        MslMangaCategory("system", "نظام", listOf("system", "نظام", "game", "gaming")),
        MslMangaCategory("reincarnation", "تناسخ", listOf("reincarnation", "تناسخ", "إعادة تجسد", "اعادة تجسد")),
        MslMangaCategory("regression", "عودة بالزمن", listOf("regression", "time travel", "returner", "عودة بالزمن", "عودة بالوقت", "ارتداد زمني")),
        MslMangaCategory("mystery", "غموض", listOf("mystery", "غموض", "لغز", "ألغاز")),
        MslMangaCategory("horror", "رعب", listOf("horror", "رعب")),
        MslMangaCategory("slice_of_life", "شريحة من الحياة", listOf("slice of life", "slice-of-life", "شريحة من الحياة", "حياة يومية")),
        MslMangaCategory("supernatural", "خارق للطبيعة", listOf("supernatural", "خارق للطبيعة", "خوارق")),
        MslMangaCategory("sci_fi", "خيال علمي", listOf("sci-fi", "sci fi", "science fiction", "خيال علمي")),
        MslMangaCategory("school", "مدرسي", listOf("school life", "school", "حياة مدرسية", "مدرسي")),
        MslMangaCategory("isekai", "إيسيكاي", listOf("isekai", "إيسيكاي", "ايسيكاي", "عالم آخر")),
        MslMangaCategory("historical", "تاريخي", listOf("historical", "تاريخي")),
        MslMangaCategory("sports", "رياضة", listOf("sports", "sport", "رياضة", "رياضي")),
        MslMangaCategory("psychological", "نفسي", listOf("psychological", "نفسي")),
        MslMangaCategory("tragedy", "مأساة", listOf("tragedy", "مأساة", "مأساوي")),
    )

    private val separators = Regex("[\\s_\\-]+")

    private fun normalize(value: String): String = value.lowercase()
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
        .replace('ة', 'ه').replace('ى', 'ي')
        .replace(separators, " ")
        .trim()

    /** Sets [category] on the matching genre filter of [filters]; returns false if this source has no such genre. */
    fun applyTo(filters: FilterList, category: MslMangaCategory): Boolean {
        val names = category.aliases.map(::normalize).toSet()
        for (filter in filters) {
            when (filter) {
                is Filter.Group<*> -> for (child in filter.state) {
                    if (child !is Filter<*> || normalize(child.name) !in names) continue
                    when (child) {
                        is Filter.TriState -> {
                            child.state = Filter.TriState.STATE_INCLUDE
                            return true
                        }
                        is Filter.CheckBox -> {
                            child.state = true
                            return true
                        }
                        else -> Unit
                    }
                }
                is Filter.Select<*> -> {
                    val index = filter.values.indexOfFirst { normalize(it.toString()) in names }
                    if (index != -1) {
                        filter.state = index
                        return true
                    }
                }
                else -> Unit
            }
        }
        return false
    }
}
