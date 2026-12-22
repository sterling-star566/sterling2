package com.sterling.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import kotlinx.coroutines.Dispatchers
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        assistant = LocalAssistant(this)
        setContent { SterlingApp(assistant, getSharedPreferences("sterling_chat", MODE_PRIVATE)) }
    }
}

@Composable
private fun SterlingApp(engine: LocalAssistant, prefs: android.content.SharedPreferences) {
    val scope = rememberCoroutineScope()
    var lines by remember { mutableStateOf(loadLines(prefs)) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(engine.status) }
    val focus = LocalFocusManager.current

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { engine.initialize() }
        status = engine.status
    }

    fun persist(items: List<ChatLine>) {
        val array = JSONArray()
        items.forEach { array.put(JSONObject().put("u", it.fromUser).put("t", it.body)) }
        prefs.edit().putString("history", array.toString()).apply()
    }
    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || busy) return
        draft = ""
        focus.clearFocus()
        val updated = lines + ChatLine(true, text)
        lines = updated
        persist(updated)
        busy = true
        scope.launch {
            val response = withContext(Dispatchers.IO) {
                try { engine.reply(updated.map { it.fromUser to it.body }) }
                catch (t: Throwable) { "I couldn't generate a reply with the local model. ${t.message ?: "Please check the model status."}" }
            }
            lines = lines + ChatLine(false, response)
            persist(lines)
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
                IconButton(onClick = { lines = emptyList(); persist(lines) }) {
                    Icon(Icons.Default.DeleteOutline, "Clear conversation", tint = Muted)
                }
            }
            HorizontalDivider(color = Color(0xFF242A38))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (engine.ready) Color(0xFF55D6A4) else Color(0xFFFFB65E)))
                Spacer(Modifier.width(8.dp))
                Text(if (engine.ready) "ON-DEVICE · OFFLINE" else "INITIALISING LOCAL MODEL", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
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
            Surface(color = Panel, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp), border = BorderStroke(1.dp, Color(0xFF252B3A))) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(Panel2).padding(start = 15.dp, end = 7.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f).padding(vertical = 9.dp), textStyle = androidx.compose.ui.text.TextStyle(color = White, fontSize = 14.sp), cursorBrush = SolidColor(Violet), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }), decorationBox = { inner -> if (draft.isEmpty()) Text("Message Sterling…", color = Muted, fontSize = 14.sp); inner() })
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = { send() }, enabled = draft.isNotBlank() && !busy, modifier = Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(if (draft.isNotBlank() && !busy) Violet else Color(0xFF303548))) {
                            Icon(Icons.Default.ArrowUpward, "Send message", tint = White)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(if (engine.ready) "Your conversation stays on this device" else status, color = Muted, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
    }
}

private fun loadLines(prefs: android.content.SharedPreferences): List<ChatLine> = try {
    val array = JSONArray(prefs.getString("history", "[]"))
    (0 until array.length()).map { val o = array.getJSONObject(it); ChatLine(o.optBoolean("u"), o.optString("t")) }
} catch (_: Throwable) { emptyList() }
