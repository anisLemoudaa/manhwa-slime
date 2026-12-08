package eu.kanade.tachiyomi.novel

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** One selectable category (genre/tag) exactly as the source plugin declares it in its own filters. */
internal data class NovelCategory(
    val sourceId: String,
    val filterKey: String,
    val filterType: String,
    val label: String,
    val value: String,
)

private val categoryHint = Regex("genre|categor|tag|تصنيف|نوع|اصناف|أصناف|فئة|فئات", RegexOption.IGNORE_CASE)
private val allLabels = setOf("all", "any", "الكل", "جميع", "الجميع", "كل التصنيفات", "none", "بدون")
private val supportedTypes = setOf("Picker", "Checkbox", "XCheckbox")

/**
 * Categories come only from what the source plugin really exposes (LNReader `filters` schema).
 * Nothing is invented: a source without genre/tag filters simply has no categories.
 */
internal fun novelCategoriesOf(source: NovelSourceRuntime): List<NovelCategory> {
    val filters = source.installed.metadata.filters ?: return emptyList()
    val out = mutableListOf<NovelCategory>()
    for ((key, element) in filters) {
        val schema = element as? JsonObject ?: continue
        val type = schema["type"]?.stringOrNull() ?: continue
        if (type !in supportedTypes) continue
        val label = schema["label"]?.stringOrNull().orEmpty()
        if (!categoryHint.containsMatchIn("$key $label")) continue
        val options = schema["options"] as? JsonArray ?: continue
        for (option in options) {
            val obj = option as? JsonObject ?: continue
            val optionLabel = obj["label"]?.stringOrNull()?.trim() ?: continue
            val optionValue = obj["value"]?.stringOrNull() ?: continue
            if (optionValue.isBlank() || optionLabel.lowercase() in allLabels) continue
            out += NovelCategory(source.id, key, type, optionLabel, optionValue)
        }
    }
    return out.distinctBy { it.filterKey + "\u0000" + it.value }.take(80)
}

/**
 * Builds the complete `filters` argument a plugin expects: every declared filter keeps its default value
 * (plugins read them unconditionally) and only the chosen category is set.
 */
internal fun novelFilterPayload(source: NovelSourceRuntime, category: NovelCategory): JsonObject? {
    val schema = source.installed.metadata.filters ?: return null
    return buildJsonObject {
        for ((key, element) in schema) {
            val obj = element as? JsonObject ?: continue
            val type = obj["type"]?.stringOrNull() ?: continue
            val value: JsonElement = if (key == category.filterKey) {
                when (type) {
                    "Picker" -> JsonPrimitive(category.value)
                    "Checkbox" -> JsonArray(listOf(JsonPrimitive(category.value)))
                    "XCheckbox" -> buildJsonObject {
                        put("include", JsonArray(listOf(JsonPrimitive(category.value))))
                        put("exclude", JsonArray(emptyList()))
                    }
                    else -> obj["value"] ?: JsonNull
                }
            } else {
                obj["value"] ?: when (type) {
                    "Checkbox" -> JsonArray(emptyList())
                    "XCheckbox" -> buildJsonObject {
                        put("include", JsonArray(emptyList()))
                        put("exclude", JsonArray(emptyList()))
                    }
                    "Switch" -> JsonPrimitive(false)
                    else -> JsonPrimitive("")
                }
            }
            put(key, buildJsonObject {
                put("type", JsonPrimitive(type))
                put("value", value)
            })
        }
    }
}

private fun JsonElement.stringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull
