package com.elena.caller

import android.Manifest
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings as SettingsIcon
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Bg = Color(0xFF0B1626)
private val Surf = Color(0xFF14243B)
private val Blue = Color(0xFF6DBBFF)
private val Dim = Color(0xFFA9BCD3)
private val Red = Color(0xFFFF8A8A)

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_NUMBER = "number"
    }

    private var open by mutableStateOf<String?>(null)
    private var tick by mutableIntStateOf(0) // goes up on resume, so permissions and the call list are read again

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) open = intent.getStringExtra(EXTRA_NUMBER)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Blue, onPrimary = Color(0xFF04213D),
                    background = Bg, onBackground = Color(0xFFE8F0FA),
                    surface = Surf, onSurface = Color(0xFFE8F0FA), onSurfaceVariant = Dim,
                    secondaryContainer = Color(0xFF1F4A7A), onSecondaryContainer = Color.White
                )
            ) { Root(open, tick, { open = it }, { tick++ }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_NUMBER)?.let { open = it }
    }

    override fun onResume() {
        super.onResume()
        tick++
    }
}

private fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

private fun Context.start(i: Intent) = try {
    startActivity(i)
} catch (e: Exception) {
    toast("No app on this phone can open that")
}

@Composable
private fun Root(open: String?, tick: Int, setOpen: (String?) -> Unit, refresh: () -> Unit) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Directory.refresh(ctx.applicationContext) } }
    val tabs = listOf(
        "Calls" to Icons.Default.Call, "Look up" to Icons.Default.Search,
        "Saved" to Icons.Default.Person, "Settings" to Icons.Default.SettingsIcon
    )
    BackHandler(open != null || tab != 0) { if (open != null) setOpen(null) else tab = 0 }
    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = Surf) {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i && open == null,
                        onClick = { setOpen(null); tab = i },
                        icon = { Icon(t.second, contentDescription = null) },
                        label = { Text(t.first) }
                    )
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            when {
                open != null -> Detail(open, tick, { setOpen(null) }, refresh)
                tab == 0 -> Calls(tick, setOpen, refresh)
                tab == 1 -> LookUp(setOpen)
                tab == 2 -> Saved(tick, setOpen)
                else -> SettingsScreen(tick, refresh)
            }
        }
    }
}

@Composable
private fun Title(s: String) =
    Text(s, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)

@Composable
private fun Panel(content: @Composable () -> Unit) = Card(
    colors = CardDefaults.cardColors(containerColor = Surf), modifier = Modifier.fillMaxWidth()
) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } }

// ---------- Setup ----------

private fun hasRole(ctx: Context) =
    ctx.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_CALL_SCREENING)

private fun wantedPermissions() = buildList {
    add(Manifest.permission.READ_CONTACTS)
    add(Manifest.permission.READ_CALL_LOG)
    add(Manifest.permission.READ_PHONE_STATE)
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}

@Composable
private fun Setup(tick: Int, refresh: () -> Unit) {
    val ctx = LocalContext.current
    val role = remember(tick) { hasRole(ctx) }
    val overlay = remember(tick) { Settings.canDrawOverlays(ctx) }
    val perms = remember(tick) { wantedPermissions().all { ctx.has(it) } }
    var asked by remember { mutableStateOf(false) }
    val askRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        refresh()
    }
    if (role && overlay && perms) return
    val appInfo = { ctx.start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
    Panel {
        Text("Finish setup", fontSize = 19.sp, fontWeight = FontWeight.Bold)
        if (!role) Step("Make this your caller ID app", "Needed, or Android will not tell the app who is calling.", "Choose") {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                askRole.launch(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
            } else ctx.toast("This phone does not support caller ID apps")
        }
        if (!overlay) Step("Show the card over calls", "Turn on \"Display over other apps\" for Elena Caller.", "Open") {
            ctx.start(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        }
        if (!perms) Step(
            "Contacts, call log, phone, notifications",
            "To recognise saved names, count earlier calls and close the card when the call ends.",
            if (asked) "App info" else "Allow"
        ) { if (asked) appInfo() else askPerms.launch(wantedPermissions().toTypedArray()) }
        Text(
            "If Android says a setting is restricted: open App info, tap the three dots, then \"Allow restricted settings\".",
            color = Dim, fontSize = 14.sp
        )
        TextButton(onClick = appInfo) { Text("Open App info") }
    }
}

@Composable
private fun Step(title: String, why: String, button: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(why, color = Dim, fontSize = 14.sp)
        }
        Button(onClick = onClick) { Text(button) }
    }
}

// ---------- Calls ----------

private data class Row1(val call: Call, val caller: Caller?, val count: Int)

@Composable
private fun Calls(tick: Int, open: (String) -> Unit, refresh: () -> Unit) {
    val ctx = LocalContext.current
    var rows by remember { mutableStateOf<List<Row1>?>(null) }
    LaunchedEffect(tick) {
        rows = withContext(Dispatchers.IO) {
            val seen = HashMap<String, Caller>()
            val out = ArrayList<Row1>()
            Lookup.calls(ctx, 200).forEach { c ->
                val last = out.lastOrNull()
                if (last != null && last.call.number == c.number && last.call.type == c.type) {
                    out[out.size - 1] = last.copy(count = last.count + 1)
                } else {
                    val who = if (c.number.isBlank()) null
                    else seen.getOrPut(c.number) { Lookup.local(ctx, c.number, withHistory = false) }
                    out.add(Row1(c, who, 1))
                }
            }
            out
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { Title("Calls") }
        item { Setup(tick, refresh) }
        val list = rows
        if (list != null && list.isEmpty()) item {
            Text(
                if (ctx.has(Manifest.permission.READ_CALL_LOG)) "No calls yet."
                else "Allow call log access to see recent calls here.", color = Dim
            )
        }
        items(list.orEmpty()) { r ->
            val kind = when (r.call.type) {
                CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                CallLog.Calls.MISSED_TYPE -> "Missed"
                CallLog.Calls.REJECTED_TYPE -> "Declined"
                CallLog.Calls.BLOCKED_TYPE -> "Blocked"
                else -> "Incoming"
            } + if (r.count > 1) " (${r.count})" else ""
            CallerRow(
                r.caller?.title ?: "Hidden number", r.caller?.spam == true,
                listOfNotNull(r.caller?.info?.display, r.caller?.info?.place?.ifEmpty { null }).joinToString(" - "),
                "$kind, ${formatTime(r.call.time)}"
            ) { if (r.caller != null) open(r.call.number) }
        }
    }
}

@Composable
private fun CallerRow(title: String, spam: Boolean, line2: String, line3: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(vertical = 6.dp)) {
        Text(
            if (spam && title != "Spam") "SPAM: $title" else title,
            fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            color = if (spam) Red else MaterialTheme.colorScheme.onBackground
        )
        if (line2.isNotEmpty()) Text(line2, color = Dim)
        if (line3.isNotEmpty()) Text(line3, color = Dim, fontSize = 14.sp)
        HorizontalDivider(Modifier.padding(top = 10.dp), color = Surf)
    }
}

// ---------- Look up ----------

@Composable
private fun LookUp(open: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title("Look up a number")
        OutlinedTextField(
            text, { text = it }, label = { Text("Phone number") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth()
        )
        Button(onClick = { open(text.trim()) }, enabled = text.count { it.isDigit() } >= 3) { Text("Look up") }
    }
}

// ---------- One number ----------

@Composable
private fun Detail(raw: String, tick: Int, close: () -> Unit, refresh: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var caller by remember(raw) { mutableStateOf<Caller?>(null) }
    var status by remember(raw) { mutableStateOf("") }
    LaunchedEffect(raw, tick) {
        val c = withContext(Dispatchers.IO) { Lookup.local(ctx, raw) }
        caller = c
        if (Lookup.canAskGoogle(ctx, c)) {
            status = "Checking Google..."
            status = try {
                val name = withContext(Dispatchers.IO) { Lookup.google(ctx, c.info) }
                if (name != null) caller = c.copy(name = name, source = Source.GOOGLE)
                if (name == null) "No business listing on Google" else ""
            } catch (e: Exception) {
                "Google check failed: ${e.message}. Check the API key in Settings."
            }
        }
    }
    val c = caller ?: return
    val saved = remember(c) { Labels.get(ctx, c.info.key) }
    var name by remember(c.info.key) { mutableStateOf(saved?.name.orEmpty()) }
    var note by remember(c.info.key) { mutableStateOf(saved?.note.orEmpty()) }
    val digits = c.info.key.filter { it.isDigit() }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = close) { Text("Back") }
        Panel {
            Text(
                if (c.spam && c.name != null) "SPAM: ${c.title}" else c.title, fontSize = 24.sp,
                fontWeight = FontWeight.Bold, color = if (c.spam) Red else MaterialTheme.colorScheme.onSurface
            )
            Text(c.info.display, fontSize = 18.sp)
            if (c.where.isNotEmpty()) Text(c.where, color = Dim)
            Text(c.source.text, color = Dim)
            if (c.history.isNotEmpty()) Text(c.history, color = Dim)
            if (status.isNotEmpty()) Text(status, color = Dim)
        }
        Panel {
            Text("Check elsewhere", fontWeight = FontWeight.Bold)
            Text("WhatsApp often shows the profile name of an unknown mobile number.", color = Dim, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { ctx.start(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits"))) },
                    enabled = c.info.key.startsWith("+")
                ) { Text("WhatsApp") }
                OutlinedButton(onClick = {
                    val q = Uri.encode("\"${c.info.display}\" OR \"${c.info.key}\"")
                    ctx.start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$q")))
                }) { Text("Google") }
            }
            OutlinedButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("number", c.info.key))
                ctx.toast("Number copied. Paste it on Truecaller, then save the name here.")
                ctx.start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.truecaller.com/reverse-phone-number-lookup")))
            }) { Text("Truecaller website") }
            OutlinedButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("number", c.info.display.filter { it.isDigit() }))
                ctx.toast("Number copied. Paste it on the PDRM page.")
                ctx.start(Intent(Intent.ACTION_VIEW, Uri.parse("https://semakmule.rmp.gov.my/")))
            }) { Text("Semak Mule (PDRM scam check)") }
        }
        Panel {
            Text("Your name for this number", fontWeight = FontWeight.Bold)
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
            fun save(spam: Boolean) {
                Labels.put(ctx, Label(c.info.key, name.trim(), spam, note.trim()))
                ctx.toast(if (spam) "Marked as spam" else "Saved")
                refresh()
            }
            Button(
                onClick = { save(saved?.spam == true) }, enabled = name.isNotBlank() || note.isNotBlank()
            ) { Text("Save") }
            if (saved?.spam == true) OutlinedButton(onClick = {
                if (name.isBlank() && note.isBlank()) { Labels.remove(ctx, c.info.key); refresh() } else save(false)
            }) { Text("Not spam") }
            else OutlinedButton(onClick = { save(true) }) { Text("Mark as spam", color = Red) }
            if (saved != null) TextButton(onClick = {
                Labels.remove(ctx, c.info.key)
                name = ""
                note = ""
                refresh()
            }) { Text("Remove from saved") }
        }
        OutlinedButton(onClick = { ctx.start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", raw, null))) }) {
            Text("Call this number")
        }
        OutlinedButton(onClick = {
            if (!Settings.canDrawOverlays(ctx)) ctx.toast("Allow \"Display over other apps\" first")
            scope.launch { Popup.show(ctx.applicationContext, c, test = true) }
        }) { Text("Preview the call card") }
    }
}

// ---------- Saved ----------

@Composable
private fun Saved(tick: Int, open: (String) -> Unit) {
    val ctx = LocalContext.current
    val all = remember(tick) { Labels.all(ctx) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item { Title("Saved names") }
        if (all.isEmpty()) item {
            Text("Nothing saved yet. Open any call, type a name or mark it as spam, and it will show the next time they ring.",
                color = Dim, modifier = Modifier.padding(top = 12.dp))
        }
        items(all, key = { it.key }) { l ->
            CallerRow(
                l.name.ifBlank { if (l.spam) "Spam" else "No name" }, l.spam, Numbers.describe(l.key).display, l.note
            ) { open(l.key) }
        }
    }
}

// ---------- Settings ----------

@Composable
private fun Toggle(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(sub, color = Dim, fontSize = 14.sp)
        }
        Switch(value, onChange)
    }
}

@Composable
private fun SettingsScreen(tick: Int, refresh: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx) }
    var spam by remember { mutableStateOf(prefs.blockSpam) }
    var foreign by remember { mutableStateOf(prefs.blockForeign) }
    var contacts by remember { mutableStateOf(prefs.showContacts) }
    var key by remember { mutableStateOf(prefs.googleKey) }
    var update by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) try {
            val text = ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            ctx.toast("${Labels.import(ctx, text)} new names added")
            refresh()
        } catch (e: Exception) {
            ctx.toast("That is not an Elena Caller file")
        }
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Title("Settings")
        Setup(tick, refresh)
        Panel {
            Toggle("Block spam", "Reject numbers marked as spam. They still appear in Calls.", spam) { spam = it; prefs.blockSpam = it }
            Toggle("Block overseas calls", "Reject foreign numbers that are not in contacts or saved.", foreign) { foreign = it; prefs.blockForeign = it }
            Toggle("Card for contacts too", "Also show the card when a saved contact calls.", contacts) { contacts = it; prefs.showContacts = it }
        }
        Panel {
            Text("Google business lookup", fontWeight = FontWeight.Bold)
            Text(
                "Finds names of shops and companies. Needs your own Google Cloud key with Places API (New) turned on; " +
                    "Google may charge for heavy use. When on, unknown calling numbers are sent to Google.",
                color = Dim, fontSize = 14.sp
            )
            OutlinedTextField(
                key, { key = it }, label = { Text("API key (empty = off)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = { prefs.googleKey = key; ctx.toast(if (key.isBlank()) "Google lookup is off" else "Key saved") }) { Text("Save key") }
        }
        Panel {
            Text("Move saved names", fontWeight = FontWeight.Bold)
            Text("Send your saved names and spam marks to your other phone, then import them there.", color = Dim, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val f = File(File(ctx.cacheDir, "share").apply { mkdirs() }, "elena-caller-names.json")
                    f.writeText(Labels.export(ctx))
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                    val send = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    send.clipData = ClipData.newRawUri("", uri)
                    ctx.start(Intent.createChooser(send, "Send saved names"))
                }) { Text("Export") }
                OutlinedButton(onClick = { import.launch("*/*") }) { Text("Import") }
            }
        }
        Panel {
            Text("Version ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold)
            if (update.isNotEmpty()) Text(update, color = Dim)
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        update = "Checking..."
                        val u = withContext(Dispatchers.IO) { Updater.check() }
                        if (!u.isNewer) update = "You have the latest version" else {
                            val apk = withContext(Dispatchers.IO) {
                                Updater.download(ctx, u.apkUrl) { p -> scope.launch { update = "Downloading ${u.tag}: $p%" } }
                            }
                            update = if (Updater.install(ctx, apk)) "Opening the installer"
                            else "Allow installs from Elena Caller, then tap Update again"
                        }
                    } catch (e: Exception) {
                        update = "Update failed: ${e.message}"
                    } finally {
                        busy = false
                    }
                }
            }) { Text("Update") }
        }
    }
}
