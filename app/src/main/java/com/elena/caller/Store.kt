package com.elena.caller

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class Label(val key: String, val name: String, val spam: Boolean, val note: String)

/** Names and spam marks the user saved. Kept in one JSON file on the phone. */
object Labels {
    private var cache: LinkedHashMap<String, Label>? = null

    private fun file(ctx: Context) = AtomicFile(File(ctx.filesDir, "labels.json"))

    @Synchronized
    private fun map(ctx: Context): LinkedHashMap<String, Label> = cache ?: run {
        val f = file(ctx)
        val m = LinkedHashMap<String, Label>()
        if (f.baseFile.exists()) parse(String(f.readFully())).forEach { m[it.key] = it }
        cache = m
        m
    }

    @Synchronized
    fun get(ctx: Context, key: String): Label? = map(ctx)[key]

    @Synchronized
    fun all(ctx: Context): List<Label> = map(ctx).values.sortedBy { it.name.lowercase() }

    @Synchronized
    fun put(ctx: Context, label: Label) {
        map(ctx)[label.key] = label
        save(ctx)
    }

    @Synchronized
    fun remove(ctx: Context, key: String) {
        map(ctx).remove(key)
        save(ctx)
    }

    /** Adds names from another phone. Names already saved here are kept. Returns how many were new. */
    @Synchronized
    fun import(ctx: Context, text: String): Int {
        val m = map(ctx)
        var added = 0
        parse(text).forEach { if (it.key !in m) { m[it.key] = it; added++ } }
        save(ctx)
        return added
    }

    @Synchronized
    fun export(ctx: Context): String {
        val arr = JSONArray()
        map(ctx).values.forEach {
            arr.put(JSONObject().put("number", it.key).put("name", it.name).put("spam", it.spam).put("note", it.note))
        }
        return JSONObject().put("app", "elenacaller").put("labels", arr).toString(1)
    }

    private fun parse(text: String): List<Label> {
        val arr = JSONObject(text).getJSONArray("labels")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Label(Numbers.key(o.getString("number")), o.optString("name"), o.optBoolean("spam"), o.optString("note"))
        }.filter { it.key.isNotEmpty() }
    }

    private fun save(ctx: Context) {
        val f = file(ctx)
        val out = f.startWrite()
        try {
            out.write(export(ctx).toByteArray())
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
    }
}

class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun put(key: String, v: Boolean) = p.edit().putBoolean(key, v).apply()

    var blockSpam: Boolean
        get() = p.getBoolean("blockSpam", true)
        set(v) = put("blockSpam", v)
    var blockForeign: Boolean
        get() = p.getBoolean("blockForeign", false)
        set(v) = put("blockForeign", v)
    var showContacts: Boolean
        get() = p.getBoolean("showContacts", false)
        set(v) = put("showContacts", v)
    var googleKey: String
        get() = p.getString("googleKey", "").orEmpty()
        set(v) = p.edit().putString("googleKey", v.trim()).apply()
    var popupY: Int
        get() = p.getInt("popupY", -1)
        set(v) = p.edit().putInt("popupY", v).apply()
}

/** Listed organisations and shared spam numbers, from directory.json in the GitHub repo with a copy inside the APK. */
object Directory {
    private const val REMOTE =
        "https://raw.githubusercontent.com/shadowakira88-lgtm/elenacaller/main/app/src/main/assets/directory.json"

    class Data(val known: Map<String, String>, val spam: Map<String, String>)

    @Volatile
    private var data: Data? = null

    private fun parse(text: String): Data {
        val o = JSONObject(text)
        fun read(name: String): Map<String, String> {
            val a = o.getJSONArray(name)
            return (0 until a.length()).associate {
                val e = a.getJSONObject(it)
                Numbers.key(e.getString("number")) to e.getString("name")
            }
        }
        return Data(read("known"), read("spam"))
    }

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "directory.json")

    fun get(ctx: Context): Data = data ?: run {
        val cached = try {
            cacheFile(ctx).takeIf { it.exists() }?.let { parse(it.readText()) }
        } catch (e: Exception) {
            null
        }
        (cached ?: parse(ctx.assets.open("directory.json").bufferedReader().use { it.readText() })).also { data = it }
    }

    /** Blocking; call off the main thread. Keeps the old list when offline. */
    fun refresh(ctx: Context) {
        try {
            val c = URL(REMOTE).openConnection() as HttpURLConnection
            c.connectTimeout = 10000
            c.readTimeout = 10000
            try {
                if (c.responseCode != 200) return
                val text = c.inputStream.bufferedReader().readText()
                data = parse(text)
                cacheFile(ctx).writeText(text)
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            // offline or a broken list: the copy we already have stays in use
        }
    }
}
