package eu.kanade.tachiyomi.novel

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

class NovelPluginStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "msl_novel_plugins").apply { mkdirs() }
    private val reposFile = File(dir, "repositories.json")
    private val installedFile = File(dir, "installed.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun repositories(): List<String> = read(reposFile, emptyList())
    fun setRepositories(values: List<String>) = write(reposFile, values.distinct())

    fun installed(): List<NovelInstalledPlugin> = read(installedFile, emptyList())
    fun setInstalled(values: List<NovelInstalledPlugin>) = write(installedFile, values)

    fun pluginFile(url: String): File = File(dir, "${sha256(url)}.js")

    fun pluginFile(item: NovelInstalledPlugin): File = File(dir, item.jsFile)

    fun savePlugin(url: String, js: String): File {
        val f = pluginFile(url)
        f.writeText(js)
        return f
    }

    fun saveIReaderBundle(url: String, js: String): File {
        val f = File(dir, "${sha256(url)}.ireader.js")
        f.writeText(js)
        return f
    }

    fun apkFile(url: String): File = File(dir, "${sha256(url)}.apk")

    fun apkFile(item: NovelInstalledPlugin): File = File(dir, item.apkFile)

    fun saveIReaderApk(url: String, bytes: ByteArray): File {
        val file = apkFile(url)
        file.outputStream().use { output -> output.write(bytes) }
        return file
    }

    fun saveLuaPlugin(url: String, lua: String): File {
        val f = File(dir, "${sha256(url)}.lua")
        f.writeText(lua)
        return f
    }

    fun luaLibraryDirectory(pluginUrl: String): File =
        File(dir, "lua-libs/${sha256(pluginUrl)}").apply { mkdirs() }

    fun saveLuaLibrary(pluginUrl: String, name: String, code: String): File {
        require(name.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) { "اسم مكتبة Lua غير صالح" }
        val file = File(luaLibraryDirectory(pluginUrl), "$name.lua")
        file.writeText(code)
        return file
    }

    fun luaLibrary(pluginUrl: String, name: String): File? {
        if (!name.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) return null
        return File(luaLibraryDirectory(pluginUrl), "$name.lua").takeIf { it.isFile }
    }

    fun deletePlugin(url: String) {
        pluginFile(url).delete()
        File(dir, "${sha256(url)}.ireader.js").delete()
        File(dir, "${sha256(url)}.lua").delete()
        File(dir, "${sha256(url)}.apk").delete()
        File(dir, "lua-libs/${sha256(url)}").deleteRecursively()
    }

    private inline fun <reified T> read(file: File, fallback: T): T {
        if (!file.exists()) return fallback
        return runCatching { json.decodeFromString<T>(file.readText()) }.getOrDefault(fallback)
    }

    private inline fun <reified T> write(file: File, value: T) {
        file.writeText(json.encodeToString(value))
    }

    companion object {
        fun sha256(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
