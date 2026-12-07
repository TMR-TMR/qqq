package app.qnet.mobile

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF080B13)
private val Glass = Color(0xFF171E2D).copy(alpha = 0.78f)
private val Stroke = Color.White.copy(alpha = 0.10f)
private val Accent = Color(0xFF9B8CFF)
private val Muted = Color(0xFF9AA5B8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { QnetApp(this) }
    }
}

private data class LocalModel(val name: String, val size: String, val uri: String)

private fun loadModels(context: Context): List<LocalModel> = runCatching {
    val raw = context.getSharedPreferences("qnet_models", Context.MODE_PRIVATE)
        .getString("items", "[]") ?: "[]"
    val array = org.json.JSONArray(raw)
    (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        LocalModel(
            item.optString("name"),
            item.optString("size"),
            item.optString("uri")
        ).takeIf { it.uri.isNotBlank() }
    }
}.getOrDefault(emptyList())

private fun saveModels(context: Context, models: List<LocalModel>) {
    val array = org.json.JSONArray()
    models.forEach { model ->
        array.put(org.json.JSONObject().apply {
            put("name", model.name)
            put("size", model.size)
            put("uri", model.uri)
        })
    }
    context.getSharedPreferences("qnet_models", Context.MODE_PRIVATE)
        .edit().putString("items", array.toString()).apply()
}

@Composable
private fun QnetApp(activity: ComponentActivity) {
    var page by remember { mutableStateOf("Chat") }
    var models by remember { mutableStateOf(loadModels(activity)) }
    var modelStatus by remember { mutableStateOf("GGUF files are checked before being added.") }
    var engineStatus by remember { mutableStateOf("No model loaded. Import a GGUF model and load it for offline inference.") }
    var loadedModelUri by remember { mutableStateOf<String?>(null) }
    var loadingModel by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val isGguf = runCatching {
                activity.contentResolver.openInputStream(uri)?.use { stream ->
                    val magic = ByteArray(4)
                    stream.read(magic) == 4 && magic.contentEquals("GGUF".toByteArray(Charsets.US_ASCII))
                } ?: false
            }.getOrDefault(false)
            if (!isGguf) {
                modelStatus = "This file is not a valid GGUF file (missing GGUF header)."
            } else {
                runCatching {
                    activity.contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val name = activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                } ?: "Local model"
                val size = activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (index >= 0 && cursor.moveToFirst()) {
                        val bytes = cursor.getLong(index)
                        if (bytes > 0) "%.2f GB".format(bytes / 1_073_741_824.0) else "Unknown size"
                    } else "Unknown size"
                } ?: "Unknown size"
                if (models.any { it.uri == uri.toString() }) {
                    modelStatus = "This model is already in your library."
                } else {
                    models = models + LocalModel(name, size, uri.toString())
                    saveModels(activity, models)
                    modelStatus = "GGUF file added. It is saved in your library for the next launch."
                }
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Glass, primary = Accent, onBackground = Color.White,
        onSurface = Color.White, secondary = Color(0xFF71D9CF)
    )) {
        Box(Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Color(0xFF141B31), Bg, Color(0xFF101A20)))
        )) {
            Box(Modifier.align(Alignment.TopEnd).padding(top = 42.dp, end = 20.dp).size(170.dp)
                .background(Accent.copy(alpha = 0.12f), CircleShape).blur(65.dp))
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp)) {
                Header()
                Spacer(Modifier.height(18.dp))
                when (page) {
                    "Chat" -> ChatScreen(loadedModelUri != null, engineStatus)
                    "Models" -> ModelsScreen(
                        models = models,
                        status = modelStatus,
                        engineStatus = engineStatus,
                        loading = loadingModel,
                        onImport = { picker.launch(arrayOf("*/*")) },
                        onLoad = { model ->
                            scope.launch {
                                loadingModel = true
                                engineStatus = "Copying model into app storage…"
                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val folder = File(activity.filesDir, "models").apply { mkdirs() }
                                        val safeName = model.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                                        val target = File(folder, safeName)
                                        activity.contentResolver.openInputStream(android.net.Uri.parse(model.uri))?.use { input ->
                                            FileOutputStream(target).use { output -> input.copyTo(output) }
                                        } ?: error("Android could not open this model file.")
                                        NativeLlama.load(target.absolutePath)
                                    }.getOrElse { it.message ?: "Model loading failed." }
                                }
                                loadingModel = false
                                if (result == null) {
                                    loadedModelUri = model.uri
                                    engineStatus = "Loaded in llama.cpp • CPU backend • ARM64"
                                } else {
                                    loadedModelUri = null
                                    engineStatus = result
                                }
                            }
                        },
                        onRemove = { model ->
                            if (loadedModelUri == model.uri) {
                                scope.launch { withContext(Dispatchers.IO) { NativeLlama.nativeUnload() } }
                                loadedModelUri = null
                                engineStatus = "Loaded model was unloaded."
                            }
                            models = models.filterNot { it.uri == model.uri }
                            saveModels(activity, models)
                            modelStatus = "Model removed from the library."
                        }
                    )
                    "Device" -> DeviceScreen(activity)
                    else -> SettingsScreen()
                }
                Spacer(Modifier.height(12.dp))
                NavigationBar(page) { page = it }
            }
        }
    }
}

@Composable
private fun Header() {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).background(Brush.linearGradient(listOf(Accent, Color(0xFF58D9D0))), RoundedCornerShape(14.dp)), Alignment.Center) {
            Text("Q", color = Color(0xFF101321), fontSize = 25.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text("Qnet", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("PRIVATE • ON-DEVICE AI", fontSize = 9.sp, letterSpacing = 1.8.sp, color = Muted)
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.border(1.dp, Stroke, CircleShape).background(Glass, CircleShape).padding(horizontal = 11.dp, vertical = 7.dp)) {
            Text("LOCAL MODE", fontSize = 9.sp, color = Color(0xFF8FE5D5), letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().background(Glass, RoundedCornerShape(24.dp))
        .border(1.dp, Stroke, RoundedCornerShape(24.dp)).padding(17.dp), content = content)
}

@Composable
private data class ChatMessage(val role: String, val text: String)

@Composable
private fun ChatScreen(modelLoaded: Boolean, engineStatus: String) {
    var draft by remember { mutableStateOf("") }
    var messages by remember { mutableStateOf(listOf<ChatMessage>()) }
    var generating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard {
            Text("Your private AI space", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("Run language models directly on your device. Prompts are processed locally by llama.cpp.", color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (modelLoaded) Color(0xFF8FE5D5) else Color(0xFFFFC66D), CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(if (modelLoaded) "Model ready • CPU inference" else "Model not loaded", color = if (modelLoaded) Color(0xFF8FE5D5) else Color(0xFFFFD18B), fontSize = 12.sp)
            }
        }
        GlassCard(Modifier.weight(1f)) {
            Text("Conversation", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (messages.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (modelLoaded) "Your local conversation starts here." else engineStatus, color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    items(messages) { message ->
                        Column(Modifier.fillMaxWidth().background(
                            if (message.role == "You") Accent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f),
                            RoundedCornerShape(14.dp)
                        ).padding(11.dp)) {
                            Text(message.role, color = if (message.role == "You") Accent else Color(0xFF8FE5D5), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(3.dp))
                            Text(message.text, color = Color.White, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                    }
                    if (generating) item { Text("Generating locally…", color = Muted, fontSize = 11.sp) }
                }
            }
        }
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Message Qnet…") },
                    enabled = modelLoaded && !generating,
                    maxLines = 4
                )
                Button(
                    enabled = modelLoaded && !generating && draft.isNotBlank(),
                    onClick = {
                        val question = draft.trim()
                        draft = ""
                        val updated = messages + ChatMessage("You", question)
                        messages = updated
                        generating = true
                        scope.launch {
                            val prompt = updated.takeLast(8).joinToString("\n") {
                                if (it.role == "You") "User: \${it.text}" else "Assistant: \${it.text}"
                            } + "\nAssistant:"
                            val answer = withContext(Dispatchers.IO) {
                                runCatching { NativeLlama.generate(prompt, 256, 0.7f) }
                                    .getOrElse { "Inference error: \${it.message ?: "unknown error"}" }
                            }
                            messages = messages + ChatMessage("Qnet", answer.ifBlank { "(No text generated.)" })
                            generating = false
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 15.dp, vertical = 13.dp)
                ) { Text("Send") }
            }
            Spacer(Modifier.height(5.dp))
            Text(if (modelLoaded) "Offline inference • llama.cpp • CPU" else "Load a GGUF model in Models to start chatting.", color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun ModelsScreen(
    models: List<LocalModel>,
    status: String,
    engineStatus: String,
    loading: Boolean,
    onImport: () -> Unit,
    onLoad: (LocalModel) -> Unit,
    onRemove: (LocalModel) -> Unit
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Model library", fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Import GGUF files, then load one into the native llama.cpp CPU engine.", color = Muted, fontSize = 12.sp)
        GlassCard {
            Text("Import a model", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("Choose a GGUF file. Qnet checks its signature and stores a persistent file reference.", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onImport, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(15.dp)) {
                Text("＋  Choose model file")
            }
        }
        Text(status, color = if (status.startsWith("GGUF file added")) Color(0xFF8FE5D5) else Muted, fontSize = 11.sp)
        GlassCard {
            Text("Inference engine", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(5.dp))
            Text(engineStatus, color = if (engineStatus.startsWith("Loaded")) Color(0xFF8FE5D5) else Muted, fontSize = 11.sp)
        }
        if (models.isEmpty()) {
            GlassCard { Text("No imported models yet", color = Muted, fontSize = 13.sp) }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(models) { model ->
                    GlassCard {
                        Text(model.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("\${model.size}  •  GGUF file", color = Muted, fontSize = 11.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onLoad(model) }, enabled = !loading, modifier = Modifier.weight(1f)) {
                                Text(if (loading) "Loading…" else "Load for chat")
                            }
                            OutlinedButton(onClick = { onRemove(model) }) { Text("Remove") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceScreen(context: Context) {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memory = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val runtime = Runtime.getRuntime()
    val cores = runtime.availableProcessors()
    val rows = listOf(
        "Manufacturer" to Build.MANUFACTURER,
        "Device" to Build.DEVICE,
        "Model" to Build.MODEL,
        "Android" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "CPU cores visible to app" to cores.toString(),
        "ABI" to (Build.SUPPORTED_ABIS.firstOrNull() ?: "Unknown"),
        "Total RAM" to "%.1f GB".format(memory.totalMem / 1_073_741_824.0),
        "Available RAM" to "%.1f GB".format(memory.availMem / 1_073_741_824.0),
        "Low-memory device" to memory.lowMemory.toString(),
        "Process ID" to Process.myPid().toString()
    )
    Column(Modifier.fillMaxSize()) {
        Text("Device intelligence", fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text("Information exposed by public Android APIs. This is not yet a full NPU or GPU capability probe.", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(rows) { (label, value) ->
                GlassCard {
                    Text(label.uppercase(), color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen() {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", fontSize = 25.sp, fontWeight = FontWeight.Bold)
        GlassCard {
            Text("Performance profile", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text("Balanced (default)", color = Color(0xFF8FE5D5), fontSize = 13.sp)
            Text("Adaptive CPU/GPU/NPU controls will be added only through supported Android and vendor APIs.", color = Muted, fontSize = 11.sp)
        }
        GlassCard {
            Text("Assistant integration", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("Android assistant role is not implemented yet.", color = Color(0xFFFFC66D), fontSize = 12.sp)
        }
        GlassCard {
            Text("About Qnet", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(5.dp))
            Text("Version 0.3.0 • Native CPU inference preview", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun NavigationBar(selected: String, onSelect: (String) -> Unit) {
    val items = listOf("Chat" to "◉", "Models" to "▦", "Device" to "◈", "Settings" to "⚙")
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).background(Glass, RoundedCornerShape(22.dp))
        .border(1.dp, Stroke, RoundedCornerShape(22.dp)).padding(5.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        items.forEach { (name, symbol) ->
            Column(Modifier.weight(1f).clickable { onSelect(name) }.background(if (selected == name) Accent.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(17.dp)).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(symbol, color = if (selected == name) Accent else Muted, fontSize = 17.sp)
                Text(name, color = if (selected == name) Color.White else Muted, fontSize = 9.sp)
            }
        }
    }
}
