package com.khalidai.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Navy = Color(0xFF0B1220)
private val Panel = Color(0xFF141F32)
private val Cyan = Color(0xFF45D6E8)
private val White = Color(0xFFF4F7FB)

data class ChatLine(val text: String, val fromUser: Boolean)

class MainActivity : ComponentActivity() {
    private var engine: Engine? = null
    private var conversation: com.google.ai.edge.litertlm.Conversation? = null
    private val lines = mutableStateListOf<ChatLine>()
    private var modelPath by mutableStateOf<String?>(null)
    private var busy by mutableStateOf(false)
    private var status by mutableStateOf("पहले अपना .litertlm मॉडल चुनें")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelPath = getSharedPreferences("khalid_ai", MODE_PRIVATE).getString("model_path", null)
        if (modelPath != null && File(modelPath!!).exists()) status = "मॉडल मिला • लोड करने के लिए तैयार"
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Cyan, background = Navy, surface = Panel,
                onBackground = White, onSurface = White
            )) {
                KhalidApp(
                    lines = lines,
                    status = status,
                    busy = busy,
                    modelReady = conversation != null,
                    onPickModel = { openModelPicker() },
                    onSend = { ask(it) },
                    onClear = { lines.clear() }
                )
            }
        }
    }

    private val modelPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) copyAndLoad(uri)
    }

    private fun openModelPicker() {
        modelPicker.launch(arrayOf("*/*"))
    }

    private fun copyAndLoad(uri: Uri) {
        lifecycleScope.launch {
            busy = true
            status = "मॉडल कॉपी हो रहा है…"
            try {
                val target = File(filesDir, "khalid-model.litertlm")
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "फाइल नहीं खुली" }.copyTo(target.outputStream())
                    }
                }
                modelPath = target.absolutePath
                getSharedPreferences("khalid_ai", MODE_PRIVATE).edit()
                    .putString("model_path", target.absolutePath).apply()
                loadEngine(target.absolutePath)
            } catch (e: Exception) {
                status = "मॉडल कॉपी नहीं हुआ: ${e.message ?: "Unknown error"}"
                busy = false
            }
        }
    }

    private suspend fun loadEngine(path: String) {
        status = "AI मॉडल लोड हो रहा है… इसमें कुछ समय लग सकता है"
        try {
            withContext(Dispatchers.IO) {
                val newEngine = Engine(EngineConfig(modelPath = path))
                newEngine.initialize()
                val newConversation = newEngine.createConversation()
                engine?.close()
                engine = newEngine
                conversation?.close()
                conversation = newConversation
            }
            status = "Khalid AI तैयार है • Offline"
        } catch (e: Exception) {
            status = "मॉडल लोड नहीं हुआ: ${e.message ?: "फाइल/डिवाइस असंगत"}"
        } finally {
            busy = false
        }
    }

    private fun ask(prompt: String) {
        if (prompt.isBlank() || busy) return
        val active = conversation
        if (active == null) {
            lines.add(ChatLine("पहले Settings में जाकर .litertlm AI मॉडल चुनें।", false))
            return
        }
        lines.add(ChatLine(prompt, true))
        busy = true
        lines.add(ChatLine("", false))
        lifecycleScope.launch {
            try {
                val answer = StringBuilder()
                withContext(Dispatchers.IO) {
                    active.sendMessageAsync(prompt).collect { part ->
                        answer.append(part)
                        runOnUiThread {
                            val last = lines.lastIndex
                            if (last >= 0 && !lines[last].fromUser) lines[last] = ChatLine(answer.toString(), false)
                        }
                    }
                }
                if (answer.isEmpty()) lines.add(ChatLine("कोई जवाब नहीं मिला।", false))
            } catch (e: Exception) {
                lines.add(ChatLine("जवाब बनाते समय समस्या: ${e.message ?: "Unknown error"}", false))
            } finally {
                busy = false
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try { conversation?.close() } catch (_: Exception) {}
        try { engine?.close() } catch (_: Exception) {}
    }
}

@Composable
private fun KhalidApp(
    lines: List<ChatLine>, status: String, busy: Boolean, modelReady: Boolean,
    onPickModel: () -> Unit, onSend: (String) -> Unit, onClear: () -> Unit
) {
    var message by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf("Auto") }
    var style by remember { mutableStateOf("सामान्य") }
    var dark by remember { mutableStateOf(true) }

    Column(Modifier.fillMaxSize().background(if (dark) Navy else Color(0xFFF1F5F9))) {
        Row(
            Modifier.fillMaxWidth().background(Panel).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Khalid AI", color = Cyan, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Your personal offline assistant", color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = { settings = !settings }) { Text(if (settings) "CHAT" else "SETTINGS", color = Cyan) }
        }

        if (settings) {
            LazyColumn(Modifier.weight(1f).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { Text("Settings", color = White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("AI MODEL", color = Cyan, fontWeight = FontWeight.Bold)
                            Text(status, color = White)
                            Button(onClick = onPickModel, modifier = Modifier.fillMaxWidth()) { Text("मॉडल चुनें (.litertlm)") }
                            Text("मॉडल फाइल बड़ी हो सकती है। एक बार फोन में सेव होने के बाद चैट ऑफलाइन चलती है।", color = Color.LightGray)
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("LANGUAGE", color = Cyan, fontWeight = FontWeight.Bold)
                            listOf("Auto", "हिंदी", "Roman Hindi", "English").forEach {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = language == it, onClick = { language = it })
                                    Text(it, color = White)
                                }
                            }
                            Text("चयनित भाषा: $language", color = Color.LightGray)
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("RESPONSE STYLE", color = Cyan, fontWeight = FontWeight.Bold)
                            listOf("सामान्य", "संक्षिप्त", "विस्तृत", "स्टेप-बाय-स्टेप").forEach {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = style == it, onClick = { style = it })
                                    Text(it, color = White)
                                }
                            }
                            Text("चयनित शैली: $style", color = Color.LightGray)
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("APPEARANCE", color = Cyan, fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Dark theme", color = White, modifier = Modifier.weight(1f))
                                Switch(checked = dark, onCheckedChange = { dark = it })
                            }
                        }
                    }
                }
                item { OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) { Text("Chat history साफ करें") } }
                item { Text("Khalid AI • Version 1.0", color = Color.Gray) }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (lines.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(top = 50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("✦", color = Cyan, style = MaterialTheme.typography.displayLarge)
                        Text("नमस्ते! मैं Khalid AI हूँ", color = White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("ऑफलाइन बातचीत शुरू करने के लिए अपना AI मॉडल Settings में चुनें।", color = Color.LightGray)
                    }
                }
                items(lines) { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.fromUser) Arrangement.End else Arrangement.Start) {
                        Surface(
                            color = if (line.fromUser) Color(0xFF164E63) else Panel,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.widthIn(max = 310.dp)
                        ) {
                            Text(line.text.ifEmpty { if (busy) "सोच रहा हूँ…" else "" }, color = White, modifier = Modifier.padding(13.dp))
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Panel).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = message, onValueChange = { message = it },
                    modifier = Modifier.weight(1f).background(Navy, RoundedCornerShape(22.dp)).padding(14.dp),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = White),
                    decorationBox = { inner ->
                        if (message.isEmpty()) Text("अपना सवाल लिखें…", color = Color.Gray)
                        inner()
                    }
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = { val q = message.trim(); if (q.isNotEmpty()) { onSend(q); message = "" } }, enabled = !busy) {
                    Text("Send")
                }
            }
        }
    }
}
