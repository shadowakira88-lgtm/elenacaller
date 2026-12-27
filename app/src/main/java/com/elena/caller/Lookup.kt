package com.elena.caller

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

enum class Source(val text: String) {
    LABEL("Saved by you"),
    CONTACT("In your contacts"),
    SPAM_LIST("On the shared spam list"),
    DIRECTORY("Matches a listed number - caller numbers can be faked"),
    GOOGLE("Business listing on Google"),
    NONE("Not found in any list"),
}

data class Caller(
    val raw: String,
    val info: NumberInfo,
    val name: String?,
    val source: Source,
    val spam: Boolean,
    val note: String = "",
    val history: String = "",
) {
    val title: String
        get() = name?.takeIf { it.isNotBlank() }
            ?: if (spam) "Spam" else if (info.foreign) "Unknown - overseas call" else "Unknown caller"
    val where: String get() = listOf(info.type, info.place).filter { it.isNotEmpty() }.joinToString(" - ")
}

data class Call(val number: String, val time: Long, val type: Int)

fun Context.has(perm: String) = checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

object Lookup {
    private val google = ConcurrentHashMap<String, String>() // memory only; "" = no listing

    /** Everything that is on the phone. Fast enough to run before the phone rings. */
    fun local(ctx: Context, raw: String, withHistory: Boolean = true): Caller {
        val info = Numbers.describe(raw)
        val history = if (withHistory) history(ctx, info.key) else ""
        val label = Labels.get(ctx, info.key)
        val contact = contactName(ctx, raw)
        val dir = Directory.get(ctx)
        return when {
            label != null -> Caller(
                raw, info, label.name.ifBlank { contact }, Source.LABEL, label.spam, label.note, history
            )
            contact != null -> Caller(raw, info, contact, Source.CONTACT, false, history = history)
            info.key in dir.spam -> Caller(raw, info, dir.spam[info.key], Source.SPAM_LIST, true, history = history)
            info.key in dir.known -> Caller(raw, info, dir.known[info.key], Source.DIRECTORY, false, history = history)
            !google[info.key].isNullOrEmpty() ->
                Caller(raw, info, google[info.key], Source.GOOGLE, false, history = history)
            else -> Caller(raw, info, null, Source.NONE, false, history = history)
        }
    }

    fun contactName(ctx: Context, raw: String): String? {
        if (raw.isBlank() || !ctx.has(Manifest.permission.READ_CONTACTS)) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(raw))
        return try {
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: Exception) {
            null
        }
    }

    fun calls(ctx: Context, limit: Int): List<Call> {
        if (!ctx.has(Manifest.permission.READ_CALL_LOG)) return emptyList()
        val out = ArrayList<Call>()
        try {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE),
                null, null, CallLog.Calls.DATE + " DESC"
            )?.use {
                while (it.moveToNext() && out.size < limit) {
                    out.add(Call(it.getString(0).orEmpty(), it.getLong(1), it.getInt(2)))
                }
            }
        } catch (e: Exception) {
            return out
        }
        return out
    }

    private fun history(ctx: Context, key: String): String {
        // compare the last digits first so the slower full parse only runs on likely matches
        val tail = key.takeLast(7)
        val past = calls(ctx, 1000).filter {
            it.type != CallLog.Calls.OUTGOING_TYPE &&
                it.number.filter(Char::isDigit).endsWith(tail) && Numbers.key(it.number) == key
        }
        if (past.isEmpty()) return if (ctx.has(Manifest.permission.READ_CALL_LOG)) "No earlier calls from this number" else ""
        val times = if (past.size == 1) "once" else "${past.size} times"
        return "Called you $times before, last on ${formatTime(past.first().time)}"
    }

    fun canAskGoogle(ctx: Context, c: Caller) =
        c.source == Source.NONE && c.info.key.startsWith("+") && Prefs(ctx).googleKey.isNotEmpty() &&
            !google.containsKey(c.info.key)

    /** Blocking. Asks Google Places for a business with exactly this phone number. Throws on network or key errors. */
    fun google(ctx: Context, info: NumberInfo): String? {
        google[info.key]?.let { return it.ifEmpty { null } }
        val c = URL("https://places.googleapis.com/v1/places:searchText").openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("X-Goog-Api-Key", Prefs(ctx).googleKey)
        c.setRequestProperty("X-Goog-FieldMask", "places.displayName,places.internationalPhoneNumber")
        try {
            c.outputStream.use {
                it.write(JSONObject().put("textQuery", info.key).put("pageSize", 5).toString().toByteArray())
            }
            if (c.responseCode != 200) throw RuntimeException("Google answered HTTP ${c.responseCode}")
            val places = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("places")
            var name: String? = null
            for (i in 0 until (places?.length() ?: 0)) {
                val p = places!!.getJSONObject(i)
                if (Numbers.key(p.optString("internationalPhoneNumber")) == info.key) {
                    name = p.optJSONObject("displayName")?.optString("text")
                    break
                }
            }
            google[info.key] = name.orEmpty()
            return name
        } finally {
            c.disconnect()
        }
    }
}

fun formatTime(ms: Long): String =
    java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(ms))
