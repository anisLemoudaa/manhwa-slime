package eu.kanade.tachiyomi.novel

import android.content.SharedPreferences
import ireader.core.prefs.Preference
import ireader.core.prefs.PreferenceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import java.util.concurrent.ConcurrentHashMap

/** Persistent PreferenceStore implementation required by IReader's source-api. */
internal class IReaderPreferenceStore(
    private val preferences: SharedPreferences,
    private val prefix: String = "",
) : PreferenceStore {
    private val cached = ConcurrentHashMap<String, Preference<*>>()

    override fun getString(key: String, defaultValue: String): Preference<String> =
        preference(key, defaultValue, { it }, { it })

    override fun getLong(key: String, defaultValue: Long): Preference<Long> =
        preference(key, defaultValue, { it.toString() }, { it.toLongOrNull() ?: defaultValue })

    override fun getInt(key: String, defaultValue: Int): Preference<Int> =
        preference(key, defaultValue, { it.toString() }, { it.toIntOrNull() ?: defaultValue })

    override fun getFloat(key: String, defaultValue: Float): Preference<Float> =
        preference(key, defaultValue, { it.toString() }, { it.toFloatOrNull() ?: defaultValue })

    override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> =
        preference(key, defaultValue, { it.toString() }, { it.toBooleanStrictOrNull() ?: defaultValue })

    override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
        preference(
            key,
            defaultValue,
            { value -> Json.encodeToString(value.toList()) },
            { raw -> runCatching { Json.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(defaultValue) },
        )

    override fun <T> getObject(
        key: String,
        defaultValue: T,
        serializer: (T) -> String,
        deserializer: (String) -> T,
    ): Preference<T> = preference(key, defaultValue, serializer) { raw ->
        runCatching { deserializer(raw) }.getOrDefault(defaultValue)
    }

    override fun <T> getJsonObject(
        key: String,
        defaultValue: T,
        serializer: KSerializer<T>,
        serializersModule: SerializersModule,
    ): Preference<T> {
        val json = Json { this.serializersModule = serializersModule; ignoreUnknownKeys = true }
        return preference(
            key,
            defaultValue,
            { value -> json.encodeToString(serializer, value) },
            { raw -> runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(defaultValue) },
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> preference(
        key: String,
        defaultValue: T,
        encode: (T) -> String,
        decode: (String) -> T,
    ): Preference<T> {
        val namespacedKey = if (prefix.isBlank()) key else "$prefix:$key"
        return cached.getOrPut(namespacedKey) {
            PersistentIReaderPreference(namespacedKey, defaultValue, encode, decode)
        } as Preference<T>
    }

    private inner class PersistentIReaderPreference<T>(
        private val preferenceKey: String,
        private val fallback: T,
        private val encode: (T) -> String,
        private val decode: (String) -> T,
    ) : Preference<T> {
        private val state = MutableStateFlow(readValue())

        private fun readValue(): T = preferences.getString(preferenceKey, null)?.let { raw ->
            runCatching { decode(raw) }.getOrDefault(fallback)
        } ?: fallback

        override fun key(): String = preferenceKey
        override fun get(): T = readValue().also { state.value = it }
        override fun set(value: T) {
            preferences.edit().putString(preferenceKey, encode(value)).apply()
            state.value = value
        }
        override fun isSet(): Boolean = preferences.contains(preferenceKey)
        override fun delete() {
            preferences.edit().remove(preferenceKey).apply()
            state.value = fallback
        }
        override fun defaultValue(): T = fallback
        override fun changes(): Flow<T> = state
        @Suppress("UNUSED_PARAMETER")
        override fun stateIn(scope: CoroutineScope): StateFlow<T> = state
    }
}
