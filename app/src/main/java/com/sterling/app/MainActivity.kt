package com.sterling.app

import android.os.Bundle
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Ink = Color(0xFF090B12)
private val Panel = Color(0xFF121622)
private val Panel2 = Color(0xFF1A2030)
private val Violet = Color(0xFF9B83FF)
private val Cyan = Color(0xFF69DCEB)
private val White = Color(0xFFF1F3FA)
private val Muted = Color(0xFF9299AA)

data class ChatLine(val fromUser: Boolean, val body: String)

class MainActivity : ComponentActivity() {
    private lateinit var assistant: LocalAssistant
    private lateinit var modelStore: LocalModelStore
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        assistant = LocalAssistant()
        modelStore = LocalModelStore(this)
        setContent {
            SterlingApp(
                assistant,
                modelStore,
                contentResolver,
                getSharedPreferences("sterling_chat", MODE_PRIVATE)
            )
        }
    }
}

@Composable
private fun SterlingApp(
    engine: LocalAssistant,
    modelStore: LocalModelStore,
    contentResolver: android.content.ContentResolver,
    prefs: android.content.SharedPreferences
) {
    val scope = rememberCoroutineScope()
    var lines by remember { mutableStateOf(loadLines(prefs)) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Checking for the verified offline model…") }
    var installJob by remember { mutableStateOf<Job?>(null) }
    val modelProgress by modelStore.progress.collectAsState()
    val focus = LocalFocusManager.current
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) installJob = scope.launch { installModel(uri, modelStore, contentResolver, engine) { status = it } }
    }

    LaunchedEffect(Unit) {
        val modelFile = withContext(Dispatchers.IO) { modelStore.verifiedModel() }
        if (modelFile == null) {
            status = "Offline model not installed. Download or import the verified GGUF to begin."
        } else {
            status = "Loading the verified Qwen model…"
            withContext(Dispatchers.IO) { engine.initialize(modelFile) }
            status = engine.status
        }
    }

    fun beginInstall(uri: Uri? = null) {
        if (installJob?.isActive == true) return
        installJob = scope.launch {
            try {
                status = if (uri == null) "Downloading the verified Qwen model…" else "Importing and verifying the selected GGUF…"
                val file = if (uri == null) {
                    modelStore.download()
                } else {
                    modelStore.import(uri, contentResolver)
                }
                status = "Model verified. Initialising llama.cpp…"
                withContext(Dispatchers.IO) { engine.initialize(file) }
                status = engine.status
            } catch (cancelled: CancellationException) {
                status = "Model installation cancelled"
                throw cancelled
            } catch (failure: Exception) {
                status = "Model setup failed: ${failure.message ?: failure.javaClass.simpleName}"
            } finally {
                installJob = null
            }
        }
    }

    fun persist(items: List<ChatLine>) {
        val array = JSONArray()
        items.forEach { array.put(JSONObject().put("u", it.fromUser).put("t", it.body)) }
        prefs.edit().putString("history", array.toString()).apply()
    }
    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || busy || !engine.ready) return
        draft = ""
        focus.clearFocus()
        val updated = lines + ChatLine(true, text)
        lines = updated
        persist(updated)
        busy = true
        val responseIndex = updated.size
        scope.launch {
            val response = try {
                withContext(Dispatchers.IO) {
                    engine.reply(updated.map { it.fromUser to it.body }) { partial ->
                        scope.launch(Dispatchers.Main) {
                            if (responseIndex < lines.size) {
                                val streamed = lines.toMutableList()
                                streamed[responseIndex] = ChatLine(false, partial)
                                lines = streamed
                                persist(streamed)
                            } else {
                                val streamed = lines + ChatLine(false, partial)
                                lines = streamed
                                persist(streamed)
                            }
                        }
                    }
                }
            } catch (failure: Exception) {
                "Local inference error: ${failure.message ?: failure.javaClass.simpleName}"
            }
            val completed = lines.toMutableList()
            if (responseIndex < completed.size) {
                completed[responseIndex] = ChatLine(false, response)
            } else {
                completed.add(ChatLine(false, response))
            }
            lines = completed
            persist(completed)
            busy = false
            status = engine.status
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = Panel, primary = Violet, onBackground = White, onSurface = White)) {
        Column(Modifier.fillMaxSize().background(Ink)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Violet, Color(0xFF4E3C9D)))), contentAlignment = Alignment.Center) {
                    Text("S", color = White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("STERLING", fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = White)
                    Text("PERSONAL INTELLIGENCE", fontSize = 9.sp, letterSpacing = 1.4.sp, color = Muted)
                }
                IconButton(onClick = { lines = emptyList(); persist(lines) }, enabled = !busy) {
                    Icon(Icons.Default.DeleteOutline, "Clear conversation", tint = Muted)
                }
            }
            HorizontalDivider(color = Color(0xFF242A38))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (engine.ready) Color(0xFF55D6A4) else Color(0xFFFFB65E)))
                Spacer(Modifier.width(8.dp))
                Text(if (engine.ready) "ON-DEVICE · OFFLINE" else "LOCAL MODEL NOT READY", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
            }
            if (lines.isEmpty()) {
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 25.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.Start) {
                    Box(Modifier.size(76.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFF56439A), Color(0xFF17152C), Ink))), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Cyan, Violet))))
                    }
                    Spacer(Modifier.height(28.dp))
                    Text("A mind that\nstays with you.", fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.SemiBold, color = White)
                    Spacer(Modifier.height(12.dp))
                    Text("Talk naturally. Think out loud. Pick up where you left off. Sterling runs its conversation engine on this device.", fontSize = 14.sp, lineHeight = 22.sp, color = Muted)
                    Spacer(Modifier.height(26.dp))
                    listOf("Help me understand something", "Let's plan an idea together", "I want to learn something new").forEach { suggestion ->
                        Surface(onClick = { draft = suggestion }, color = Panel, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Color(0xFF272D3C)), modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp)) {
                            Text(suggestion, Modifier.padding(horizontal = 15.dp, vertical = 14.dp), fontSize = 13.sp, color = Color(0xFFD4D8E4))
                        }
                    }
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 14.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(lines) { line ->
                        if (line.fromUser) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Surface(color = Color(0xFF292342), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 5.dp), modifier = Modifier.widthIn(max = 310.dp)) {
                                    Text(line.body, Modifier.padding(14.dp), color = White, fontSize = 14.sp, lineHeight = 21.sp)
                                }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.Top) {
                                Box(Modifier.padding(top = 2.dp).size(27.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Violet, Color(0xFF34305C)))), contentAlignment = Alignment.Center) { Text("S", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("STERLING", fontSize = 9.sp, letterSpacing = 1.2.sp, color = Violet, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(5.dp))
                                    Text(line.body, color = White, fontSize = 14.sp, lineHeight = 22.sp)
                                }
                            }
                        }
                    }
                    if (busy) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = Violet); Spacer(Modifier.width(10.dp)); Text("Thinking locally…", color = Muted, fontSize = 12.sp) } }
                }
            }
            if (!engine.ready) {
                Surface(
                    color = Panel,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0xFF292F40)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text("OFFLINE MODEL SETUP", color = Violet, fontSize = 10.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(status, color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                        if (modelProgress.active) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { modelProgress.fraction },
                                modifier = Modifier.fillMaxWidth(),
                                color = Violet,
                                trackColor = Panel2
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                "${modelProgress.downloadedBytes / 1_000_000} / ${modelProgress.totalBytes / 1_000_000} MB",
                                color = Muted,
                                fontSize = 10.sp,
                                modifier = Modifier.align(Alignment.End)
                            )
                            TextButton(onClick = { installJob?.cancel() }, modifier = Modifier.align(Alignment.End)) {
                                Text("Cancel", color = Violet)
                            }
                        } else {
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { beginInstall() }, colors = ButtonDefaults.buttonColors(containerColor = Violet)) {
                                    Text("Download 491 MB", color = White)
                                }
                                OutlinedButton(onClick = { modelPicker.launch(arrayOf("*/*")) }) {
                                    Text("Import GGUF", color = White)
                                }
                            }
                            Text("The model is stored privately on this device and verified with SHA-256.", color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                        }
                    }
                }
            }
            Surface(color = Panel, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp), border = BorderStroke(1.dp, Color(0xFF252B3A))) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(Panel2).padding(start = 15.dp, end = 7.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f).padding(vertical = 9.dp), textStyle = androidx.compose.ui.text.TextStyle(color = White, fontSize = 14.sp), cursorBrush = SolidColor(Violet), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }), decorationBox = { inner -> if (draft.isEmpty()) Text("Message Sterling…", color = Muted, fontSize = 14.sp); inner() })
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = { send() }, enabled = draft.isNotBlank() && !busy && engine.ready, modifier = Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(if (draft.isNotBlank() && !busy && engine.ready) Violet else Color(0xFF303548))) {
                            Icon(Icons.Default.ArrowUpward, "Send message", tint = White)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(if (engine.ready) "Your conversation stays on this device" else "Install the local model to start chatting", color = Muted, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
    }
}

private suspend fun installModel(
    uri: Uri,
    modelStore: LocalModelStore,
    contentResolver: android.content.ContentResolver,
    engine: LocalAssistant,
    updateStatus: (String) -> Unit
) {
    try {
        updateStatus("Importing and verifying the selected GGUF…")
        val model = modelStore.import(uri, contentResolver)
        updateStatus("Model verified. Initialising llama.cpp…")
        withContext(Dispatchers.IO) { engine.initialize(model) }
        updateStatus(engine.status)
    } catch (cancelled: CancellationException) {
        updateStatus("Model import cancelled")
        throw cancelled
    } catch (failure: Exception) {
        updateStatus("Model setup failed: ${failure.message ?: failure.javaClass.simpleName}")
    }
}

private fun loadLines(prefs: android.content.SharedPreferences): List<ChatLine> = try {
    val array = JSONArray(prefs.getString("history", "[]"))
    (0 until array.length()).map { val o = array.getJSONObject(it); ChatLine(o.optBoolean("u"), o.optString("t")) }
} catch (_: Throwable) { emptyList() }
