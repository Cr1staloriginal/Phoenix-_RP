package dev.cr1stalik.phoenixrp

import android.os.Bundle
import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.cr1stalik.phoenixrp.data.*
import dev.cr1stalik.phoenixrp.domain.GgufModelInspector
import dev.cr1stalik.phoenixrp.domain.LocalModelCatalog
import dev.cr1stalik.phoenixrp.domain.LocalModelPreset
import dev.cr1stalik.phoenixrp.domain.FandomTextImporter
import dev.cr1stalik.phoenixrp.domain.FandomApiClient
import dev.cr1stalik.phoenixrp.domain.FandomCharacterParser
import dev.cr1stalik.phoenixrp.domain.FandomSearchResult
import dev.cr1stalik.phoenixrp.domain.ImportedReference
import dev.cr1stalik.phoenixrp.domain.CharacterJsonExporter
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Ink = androidx.compose.ui.graphics.Color(0xFF171923)
private val Violet = androidx.compose.ui.graphics.Color(0xFF7866D8)
private val Muted = androidx.compose.ui.graphics.Color(0xFF777B8B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent { PhoenixTheme { PhoenixApp() } }
    }
}

@Composable
private fun PhoenixTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("phoenix_ui", android.content.Context.MODE_PRIVATE) }
    var dark by rememberSaveable { mutableStateOf(preferences.getBoolean("dark_theme", true)) }
    var accent by rememberSaveable { mutableStateOf(preferences.getString("accent", "violet") ?: "violet") }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    val accentColor = when (accent) {
        "blue" -> androidx.compose.ui.graphics.Color(0xFF5795E8)
        "emerald" -> androidx.compose.ui.graphics.Color(0xFF36A889)
        "rose" -> androidx.compose.ui.graphics.Color(0xFFE477A0)
        "amber" -> androidx.compose.ui.graphics.Color(0xFFE0A13B)
        else -> androidx.compose.ui.graphics.Color(0xFF9A83F5)
    }
    val secondaryColor = when (accent) {
        "blue" -> androidx.compose.ui.graphics.Color(0xFF8FC5F4)
        "emerald" -> androidx.compose.ui.graphics.Color(0xFF8BD7BD)
        "rose" -> androidx.compose.ui.graphics.Color(0xFFF0ABC1)
        "amber" -> androidx.compose.ui.graphics.Color(0xFFF1CB83)
        else -> androidx.compose.ui.graphics.Color(0xFFB5A6FF)
    }
    val colors = if (dark) darkColorScheme(
        primary = accentColor,
        secondary = secondaryColor,
        background = androidx.compose.ui.graphics.Color(0xFF101116),
        surface = androidx.compose.ui.graphics.Color(0xFF1A1D26),
        surfaceVariant = androidx.compose.ui.graphics.Color(0xFF252936),
        onBackground = androidx.compose.ui.graphics.Color(0xFFF1F0F7),
        onSurface = androidx.compose.ui.graphics.Color(0xFFF1F0F7)
    ) else lightColorScheme(
        primary = accentColor,
        secondary = secondaryColor,
        background = androidx.compose.ui.graphics.Color(0xFFF6F5FA),
        surface = androidx.compose.ui.graphics.Color(0xFFFFFFFF),
        surfaceVariant = androidx.compose.ui.graphics.Color(0xFFECEAF3),
        onBackground = androidx.compose.ui.graphics.Color(0xFF20212A),
        onSurface = androidx.compose.ui.graphics.Color(0xFF20212A)
    )

    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalThemeToggle provides { showSettings = true }) { content() }
        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("Оформление Phoenix RP") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Режим приложения", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = dark,
                                onClick = { dark = true; preferences.edit().putBoolean("dark_theme", true).apply() },
                                label = { Text("Тёмная") }
                            )
                            FilterChip(
                                selected = !dark,
                                onClick = { dark = false; preferences.edit().putBoolean("dark_theme", false).apply() },
                                label = { Text("Светлая") }
                            )
                        }
                        Text("Акцентный цвет", style = MaterialTheme.typography.labelLarge)
                        listOf(
                            listOf("violet" to "Фиолетовый", "blue" to "Синий", "emerald" to "Изумрудный"),
                            listOf("rose" to "Розовый", "amber" to "Янтарный")
                        ).forEach { group ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                group.forEach { (key, label) ->
                                    FilterChip(
                                        selected = accent == key,
                                        onClick = { accent = key; preferences.edit().putString("accent", key).apply() },
                                        label = { Text(label, maxLines = 1) }
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Готово") } }
            )
        }
    }
}
private val LocalThemeToggle = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

@Composable
private fun PhoenixApp(vm: PhoenixViewModel = viewModel()) {
    val context = LocalContext.current
    val stories by vm.stories.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val activeModelId by vm.activeModelId.collectAsStateWithLifecycle()
    val appScope = rememberCoroutineScope()
    var modelDownloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadingModelId by remember { mutableStateOf<String?>(null) }
    val recommendedModel = remember(context) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memoryInfo)
        val freeStorage = StatFs(context.filesDir.absolutePath).availableBytes
        LocalModelCatalog.recommend(memoryInfo.totalMem, freeStorage)
    }
    var storyId by rememberSaveable { mutableStateOf("default") }
    var screen by rememberSaveable { mutableStateOf("stories") }
    var activeCharacter by remember { mutableStateOf<RpCharacterEntity?>(null) }
    var editingCharacter by remember { mutableStateOf<RpCharacterEntity?>(null) }
    val characters by vm.characters(storyId).collectAsStateWithLifecycle(emptyList())
    val exportCharacters = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(CharacterJsonExporter.toJson(characters)) }
                ?: error("Не удалось создать файл экспорта")
        }.onFailure { android.widget.Toast.makeText(context, it.message ?: "Ошибка экспорта", android.widget.Toast.LENGTH_LONG).show() }
    }
    val openCharacterJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Не удалось прочитать JSON-файл")
            }.onSuccess { raw ->
                vm.importCharactersJson(storyId, raw) { success, message ->
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                }
            }.onFailure {
                android.widget.Toast.makeText(context, it.message ?: "Ошибка чтения JSON", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val openModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) appScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val dir = File(context.filesDir, "models").apply { mkdirs() }
                    val name = "model_${System.currentTimeMillis()}.gguf"
                    val file = File(dir, name)
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            file.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("Не удалось прочитать файл")
                        val info = GgufModelInspector.inspect(file)
                        if (!info.isGguf) error(info.warning ?: "Файл не является корректной GGUF-моделью.")
                        LocalModelEntity(UUID.randomUUID().toString(), name, file.absolutePath, info.sizeBytes)
                    } catch (error: Throwable) {
                        file.delete()
                        throw error
                    }
                }
            }.onSuccess { model ->
                vm.addModel(model)
                android.widget.Toast.makeText(context, "Модель импортирована и выбрана активной.", android.widget.Toast.LENGTH_LONG).show()
            }.onFailure {
                android.widget.Toast.makeText(context, it.message ?: "Ошибка импорта", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val contentWidth = if (maxWidth > 700.dp) 680.dp else maxWidth
            Column(
                Modifier.widthIn(max = contentWidth).fillMaxWidth().align(Alignment.TopCenter)
                    .fillMaxHeight().imePadding().padding(horizontal = if (maxWidth < 360.dp) 12.dp else 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (screen == "chat" && activeCharacter != null) {
                    ChatScreen(activeCharacter!!, vm, activeModelName = models.firstOrNull { it.id == activeModelId }?.name, onBack = { screen = "characters" })
                } else {
                    Header(onTheme = LocalThemeToggle.current)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (screen) {
                            "stories" -> StoriesScreen(stories, storyId, onSelect = { storyId = it; screen = "characters" }, onCreate = vm::createStory, onDelete = vm::deleteStory)
                            "characters" -> CharactersScreen(
                                storyId, characters,
                                onCreate = { editingCharacter = null; screen = "editor" },
                                onEdit = { editingCharacter = it; screen = "editor" },
                                onChat = { activeCharacter = it; screen = "chat" },
                                onDelete = vm::deleteCharacter,
                                onImport = { raw, done -> vm.importCharactersJson(storyId, raw, done) },
                                onImportFile = { openCharacterJson.launch(arrayOf("application/json", "text/json", "*/*")) },
                                onExport = { exportCharacters.launch("phoenix-characters.json") },
                                onBack = { screen = "stories" }
                            )
                            "editor" -> CharacterEditor(
                                editingCharacter,
                                onSave = { name, desc, appearance, background, speech, opening ->
                                    val old = editingCharacter
                                    if (old == null) vm.createCharacter(storyId, name, desc, appearance, background, speech, opening)
                                    else vm.updateCharacter(old.copy(name = name, description = desc, appearance = appearance, background = background, speechStyle = speech, opening = opening))
                                    screen = "characters"
                                },
                                onBack = { screen = "characters" }
                            )
                            "models" -> ModelsScreen(
                                models = models,
                                activeModelId = activeModelId,
                                recommendedModel = recommendedModel,
                                downloadProgress = modelDownloadProgress,
                                downloadingModelId = downloadingModelId,
                                onDownloadPreset = { preset ->
                                    if (downloadingModelId == null) appScope.launch {
                                        downloadingModelId = preset.id
                                        modelDownloadProgress = 0f
                                        runCatching {
                                            downloadModel(context, preset) { modelDownloadProgress = it }
                                        }.onSuccess { model ->
                                            vm.addModel(model)
                                            android.widget.Toast.makeText(context, "${preset.title} загружена и выбрана активной моделью.", android.widget.Toast.LENGTH_LONG).show()
                                        }.onFailure {
                                            android.widget.Toast.makeText(context, it.message ?: "Не удалось загрузить модель.", android.widget.Toast.LENGTH_LONG).show()
                                        }
                                        modelDownloadProgress = null
                                        downloadingModelId = null
                                    }
                                },
                                onImport = { openModel.launch(arrayOf("application/octet-stream", "*/*")) },
                                onSelect = vm::setActiveModel,
                                onDelete = vm::deleteModel
                            )
                            "memory" -> MemoryScreen(storyId, vm)
                            "fandom" -> FandomScreen(storyId, vm)
                        }
                    }
                    if (screen != "editor") {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            listOf(
                                Triple("stories", "Истории", "⌂"),
                                Triple("characters", "Герои", "♙"),
                                Triple("memory", "Память", "✧"),
                                Triple("models", "Модели", "◈"),
                                Triple("fandom", "Fandom", "⌕")
                            ).forEach { (key, label, glyph) ->
                                NavigationBarItem(
                                    selected = screen == key,
                                    onClick = { screen = key },
                                    icon = { Text(glyph, style = MaterialTheme.typography.titleMedium) },
                                    label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(onTheme: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth()
            .background(
                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.96f), MaterialTheme.colorScheme.secondary.copy(alpha = 0.78f))
                ),
                shape = RoundedCornerShape(24.dp)
            )
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Box(
                Modifier.size(42.dp).background(
                    androidx.compose.ui.graphics.Color.White.copy(alpha = 0.18f),
                    RoundedCornerShape(15.dp)
                ),
                contentAlignment = Alignment.Center
            ) {
                Text("✦", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.headlineSmall)
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("PHOENIX RP", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                Text("Твоя история начинается здесь", color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.labelSmall)
            }
        }
        TextButton(
            onClick = onTheme,
            colors = ButtonDefaults.textButtonColors(contentColor = androidx.compose.ui.graphics.Color.White)
        ) { Text("Оформление") }
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun StoriesScreen(
    stories: List<RpStoryEntity>,
    selected: String,
    onSelect: (String) -> Unit,
    onCreate: (String, String) -> Unit,
    onDelete: (String) -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        SectionHeading("Твои истории", "Создавай отдельные миры — у каждого будут свои герои, диалоги и воспоминания.")
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Новая вселенная", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    title, { title = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("Название истории") },
                    singleLine = true
                )
                OutlinedTextField(
                    description, { description = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("Краткое описание мира") },
                    minLines = 2,
                    maxLines = 3
                )
                Button(
                    onClick = { onCreate(title, description); title = ""; description = "" },
                    enabled = title.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("＋  Создать историю") }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Сохранённые миры", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("${stories.size}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        if (stories.isEmpty()) {
            EmptyState("Пока здесь тихо", "Создай первую историю, чтобы добавить персонажей.")
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(stories, key = { it.id }) { story ->
                    val active = story.id == selected
                    Card(
                        Modifier.fillMaxWidth().clickable { onSelect(story.id) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                Modifier.size(44.dp).background(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
                                    RoundedCornerShape(15.dp)
                                ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("✧", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineSmall)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(story.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(story.description.ifBlank { "Личная RP-вселенная" }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                Text(if (active) "Текущая история" else "Открыть историю", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                            if (story.id != "default") {
                                TextButton(onClick = { onDelete(story.id) }) { Text("Удалить") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(title: String, description: String) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
    ) {
        Column(
            Modifier.fillMaxWidth().padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("✦", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineMedium)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
@Composable
private fun CharactersScreen(
    storyId: String,
    characters: List<RpCharacterEntity>,
    onCreate: () -> Unit,
    onEdit: (RpCharacterEntity) -> Unit,
    onChat: (RpCharacterEntity) -> Unit,
    onDelete: (String) -> Unit,
    onImport: (String, (Boolean, String) -> Unit) -> Unit,
    onImportFile: () -> Unit,
    onExport: () -> Unit,
    onBack: () -> Unit
) {
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("Импорт персонажей") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Вставь JSON-объект или массив. Поля: name, description, appearance, background, speechStyle и opening.")
                    OutlinedTextField(importText, { importText = it }, Modifier.fillMaxWidth(), label = { Text("JSON") }, minLines = 5, maxLines = 9)
                    importError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onImport(importText) { success, message ->
                        if (success) { showImport = false; importText = ""; importError = null }
                        else importError = message
                    }
                }) { Text("Импортировать") }
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text("Отмена") } }
        )
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SectionHeading("Персонажи", "Собери состав героев для этой истории.")
            TextButton(onClick = onBack) { Text("← Истории") }
        }
        Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) { Text("＋  Создать персонажа") }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { showImport = true; importError = null }) { Text("Вставить JSON") }
                TextButton(onClick = onImportFile) { Text("Из файла") }
                TextButton(onClick = onExport) { Text("Экспорт") }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Твои герои", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("${characters.size}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        if (characters.isEmpty()) {
            EmptyState("Герои ещё не созданы", "Добавь персонажа вручную или найди его во вселенной Fandom.")
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(characters, key = { it.id }) { character ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    Modifier.size(42.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f), RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center
                                ) { Text("♙", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge) }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(character.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(character.description.ifBlank { "Описание пока не заполнено" }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { onChat(character) }, Modifier.weight(1f)) { Text("Начать RP") }
                                OutlinedButton(onClick = { onEdit(character) }) { Text("Изменить") }
                                TextButton(onClick = { onDelete(character.id) }) { Text("Удалить") }
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun CharacterEditor(
    character: RpCharacterEntity?,
    onSave: (String, String, String, String, String, String) -> Unit,
    onBack: () -> Unit
) {
    var name by remember(character?.id) { mutableStateOf(character?.name ?: "") }
    var description by remember(character?.id) { mutableStateOf(character?.description ?: "") }
    var appearance by remember(character?.id) { mutableStateOf(character?.appearance ?: "") }
    var background by remember(character?.id) { mutableStateOf(character?.background ?: "") }
    var speech by remember(character?.id) { mutableStateOf(character?.speechStyle ?: "") }
    var opening by remember(character?.id) { mutableStateOf(character?.opening ?: "") }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeading(if (character == null) "Новый персонаж" else "Карточка персонажа", "Опиши личность, внешний вид и то, как начинается ваша история.")
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Основное", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Имя персонажа") }, singleLine = true)
                        OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text("Характер и личность") }, minLines = 3)
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Портрет героя", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(appearance, { appearance = it }, Modifier.fillMaxWidth(), label = { Text("Внешность") }, minLines = 2)
                        OutlinedTextField(background, { background = it }, Modifier.fillMaxWidth(), label = { Text("Биография и прошлое") }, minLines = 3)
                        OutlinedTextField(speech, { speech = it }, Modifier.fillMaxWidth(), label = { Text("Манера речи") }, minLines = 2)
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Начало истории", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(opening, { opening = it }, Modifier.fillMaxWidth(), label = { Text("Первая сцена") }, minLines = 3)
                    }
                }
            }
        }
        Button(onClick = { onSave(name.trim(), description, appearance, background, speech, opening) }, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Сохранить персонажа")
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Отмена") }
    }
}
@Composable
private fun ChatScreen(
    character: RpCharacterEntity,
    vm: PhoenixViewModel,
    activeModelName: String?,
    onBack: () -> Unit
) {
    val messages by vm.messages(character.id).collectAsStateWithLifecycle(emptyList())
    val generation by vm.generationState(character.id).collectAsStateWithLifecycle(ChatGenerationState())
    var draft by rememberSaveable(character.id) { mutableStateOf("") }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(character.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    activeModelName?.let { "●  $it" } ?: "Модель не выбрана",
                    color = if (activeModelName == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            TextButton(onClick = onBack) { Text("← Назад") }
        }
        if (activeModelName == null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    "Чтобы начать диалог, сначала добавь GGUF-модель в разделе «Модели».",
                    Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(vertical = 5.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    EmptyState("Начни разговор", "Напиши первое сообщение — персонаж ответит с учётом своей карточки и истории.")
                }
            }
            items(messages, key = { it.id }) { msg ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (msg.fromUser) Arrangement.End else Arrangement.Start
                ) {
                    Card(
                        Modifier.widthIn(max = 320.dp),
                        shape = RoundedCornerShape(
                            topStart = 20.dp,
                            topEnd = 20.dp,
                            bottomStart = if (msg.fromUser) 20.dp else 5.dp,
                            bottomEnd = if (msg.fromUser) 5.dp else 20.dp
                        ),
                        colors = CardDefaults.cardColors(
                            containerColor = if (msg.fromUser) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                if (msg.fromUser) "Ты" else character.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(msg.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (generation.isGenerating) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Персонаж пишет ответ…", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        generation.error?.let { error ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Text(error, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                draft, { draft = it },
                Modifier.weight(1f),
                label = { Text("Твоё сообщение") },
                maxLines = 4,
                enabled = !generation.isGenerating && activeModelName != null
            )
            Button(
                onClick = { vm.sendMessage(character, draft); draft = "" },
                enabled = draft.isNotBlank() && activeModelName != null && !generation.isGenerating,
                modifier = Modifier.height(56.dp),
                contentPadding = PaddingValues(horizontal = 15.dp, vertical = 8.dp)
            ) { Text("➤") }
        }
    }
}
@Composable
private fun ModelsScreen(
    models: List<LocalModelEntity>,
    activeModelId: String?,
    recommendedModel: LocalModelPreset,
    downloadProgress: Float?,
    downloadingModelId: String?,
    onDownloadPreset: (LocalModelPreset) -> Unit,
    onImport: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (LocalModelEntity) -> Unit
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("Локальные нейросети", style = MaterialTheme.typography.headlineSmall)
        Text("Три готовых варианта Qwen3 и импорт собственных GGUF-моделей. После загрузки локальная генерация работает без интернета.", color = Muted)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LocalModelCatalog.presets, key = { it.id }) { preset ->
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = if (preset.id == recommendedModel.id) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(preset.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (preset.id == recommendedModel.id) Text("Для устройства", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(preset.tier, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        Text(preset.description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Text("GGUF Q4_K_M · около ${String.format("%.2f", preset.approximateBytes / 1_000_000_000.0)} ГБ", color = Muted, style = MaterialTheme.typography.labelSmall)
                        if (downloadingModelId == preset.id && downloadProgress != null) {
                            LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
                            Text("Загрузка: ${(downloadProgress * 100).toInt()}%", color = MaterialTheme.colorScheme.primary)
                        }
                        Button(onClick = { onDownloadPreset(preset) }, enabled = downloadingModelId == null, modifier = Modifier.fillMaxWidth()) {
                            Text(if (downloadingModelId == preset.id) "Загрузка…" else "Скачать модель")
                        }
                    }
                }
            }
            item {
                OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Импортировать свою GGUF-модель") }
                Text("Установленные модели", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (models.isEmpty()) Text("Пока нет загруженных моделей.", color = Muted)
            }
            items(models, key = { it.id }) { model ->
                val selected = model.id == activeModelId
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(model.name, style = MaterialTheme.typography.titleSmall)
                        Text(String.format("%.2f GB", model.sizeBytes / 1_000_000_000.0), color = Muted)
                        Text(if (selected) "Активная модель" else "Импортирована", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!selected) Button(onClick = { onSelect(model.id) }, modifier = Modifier.weight(1f)) { Text("Выбрать") }
                            else Text("Выбрана", Modifier.weight(1f).align(Alignment.CenterVertically), color = MaterialTheme.colorScheme.primary)
                            TextButton(onClick = { onDelete(model) }) { Text("Удалить") }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun MemoryScreen(storyId: String, vm: PhoenixViewModel) {
    val memories by vm.memories(storyId).collectAsStateWithLifecycle(emptyList())
    var note by rememberSaveable(storyId) { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading("Память истории", "Сохраняй важные события и факты, которые персонажам стоит помнить.")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Новая заметка", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Что важно запомнить?") }, minLines = 3)
                Button(
                    onClick = { vm.addMemory(storyId, null, note); note = "" },
                    enabled = note.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("＋  Сохранить воспоминание") }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Сохранённые заметки", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("${memories.size}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        if (memories.isEmpty()) {
            EmptyState("Память пока пуста", "Добавленные заметки будут включаться в контекст RP-диалогов.")
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(memories, key = { it.id }) { memory ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(13.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
                            Text("✧", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(memory.content, style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { vm.deleteMemory(memory.id) }, contentPadding = PaddingValues(0.dp)) { Text("Удалить заметку") }
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun FandomScreen(storyId: String, vm: PhoenixViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var wikiUrl by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var articleUrl by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<FandomSearchResult>>(emptyList()) }
    var loadedArticle by remember { mutableStateOf<ImportedReference?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var isSearching by remember { mutableStateOf(false) }
    var isLoadingArticle by remember { mutableStateOf(false) }
    var draftName by rememberSaveable { mutableStateOf("") }
    var draftDescription by rememberSaveable { mutableStateOf("") }
    var draftAppearance by rememberSaveable { mutableStateOf("") }
    var draftBackground by rememberSaveable { mutableStateOf("") }
    var draftSpeech by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(loadedArticle) {
        loadedArticle?.let { article ->
            runCatching { FandomCharacterParser.parse(article) }.onSuccess { parsed ->
                draftName = parsed.name
                draftDescription = parsed.description
                draftAppearance = parsed.appearance
                draftBackground = parsed.background
                draftSpeech = parsed.speechStyle
            }
        }
    }

    fun loadArticle(url: String) {
        if (isLoadingArticle) return
        isLoadingArticle = true
        error = null
        articleUrl = url
        scope.launch {
            FandomTextImporter.fetchFromUrl(url).fold(
                onSuccess = { loadedArticle = it },
                onFailure = { error = it.message ?: "Не удалось загрузить статью." }
            )
            isLoadingArticle = false
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeading("Импорт из Fandom", "Найди героя в нужной вселенной. Phoenix RP подготовит редактируемую карточку персонажа.")
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(bottom = 8.dp)
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Выбери вселенную", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            wikiUrl, { wikiUrl = it; error = null },
                            Modifier.fillMaxWidth(),
                            label = { Text("Адрес wiki") },
                            placeholder = { Text("https://название.fandom.com") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            query, { query = it; error = null },
                            Modifier.fillMaxWidth(),
                            label = { Text("Имя персонажа") },
                            singleLine = true
                        )
                        Button(
                            onClick = {
                                isSearching = true
                                error = null
                                results = emptyList()
                                scope.launch {
                                    FandomApiClient.search(wikiUrl, query).fold(
                                        onSuccess = { found ->
                                            results = found
                                            if (found.isEmpty()) error = "По этому запросу ничего не найдено."
                                        },
                                        onFailure = { error = it.message ?: "Не удалось выполнить поиск." }
                                    )
                                    isSearching = false
                                }
                            },
                            enabled = wikiUrl.isNotBlank() && query.trim().length >= 2 && !isSearching,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isSearching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Text("⌕  Найти персонажа")
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Или вставь ссылку на статью", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            articleUrl, { articleUrl = it; error = null },
                            Modifier.fillMaxWidth(),
                            label = { Text("Ссылка Fandom") },
                            singleLine = true
                        )
                        OutlinedButton(
                            onClick = { loadArticle(articleUrl) },
                            enabled = articleUrl.isNotBlank() && !isLoadingArticle,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isLoadingArticle) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Text("Загрузить статью")
                        }
                    }
                }
            }
            error?.let { message ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(message, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (results.isNotEmpty()) {
                item { Text("Результаты поиска", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                items(results, key = { it.pageUrl }) { result ->
                    Card(
                        Modifier.fillMaxWidth().clickable(enabled = !isLoadingArticle) { loadArticle(result.pageUrl) }
                    ) {
                        Row(Modifier.fillMaxWidth().padding(13.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(38.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f), RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center
                            ) { Text("⌕", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge) }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(result.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                if (result.snippet.isNotBlank()) Text(result.snippet, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                Text("Нажми, чтобы открыть статью", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            loadedArticle?.let { article ->
                val parsed = runCatching { FandomCharacterParser.parse(article) }.getOrNull()
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("2. Проверь карточку", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(article.title, style = MaterialTheme.typography.titleLarge)
                            Text("Источник: ${article.sourceUrl}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            if (parsed == null) {
                                Text("Не удалось разобрать статью. Попробуй другую страницу Fandom.", color = MaterialTheme.colorScheme.error)
                            } else {
                                OutlinedTextField(draftName, { draftName = it }, Modifier.fillMaxWidth(), label = { Text("Имя персонажа") }, singleLine = true)
                                OutlinedTextField(draftDescription, { draftDescription = it }, Modifier.fillMaxWidth(), label = { Text("Характер и описание") }, minLines = 4)
                                OutlinedTextField(draftAppearance, { draftAppearance = it }, Modifier.fillMaxWidth(), label = { Text("Внешность") }, minLines = 2)
                                OutlinedTextField(draftBackground, { draftBackground = it }, Modifier.fillMaxWidth(), label = { Text("Биография и прошлое") }, minLines = 3)
                                OutlinedTextField(draftSpeech, { draftSpeech = it }, Modifier.fillMaxWidth(), label = { Text("Манера речи") }, minLines = 2)
                                Button(
                                    onClick = {
                                        val edited = parsed.copy(
                                            name = draftName.trim(),
                                            description = draftDescription.trim(),
                                            appearance = draftAppearance.trim(),
                                            background = draftBackground.trim(),
                                            speechStyle = draftSpeech.trim()
                                        )
                                        vm.importFandomCharacter(storyId, edited) { success, message ->
                                            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                                            if (success) {
                                                loadedArticle = null
                                                results = emptyList()
                                                query = ""
                                                articleUrl = ""
                                            } else error = message
                                        }
                                    },
                                    enabled = draftName.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("＋  Добавить персонажа в историю") }
                            }
                        }
                    }
                }
            }
        }
    }
}
private suspend fun downloadModel(
    context: Context,
    preset: LocalModelPreset,
    onProgress: (Float) -> Unit
): LocalModelEntity = withContext(Dispatchers.IO) {
    val availableBytes = StatFs(context.filesDir.absolutePath).availableBytes
    require(availableBytes > preset.approximateBytes + 300_000_000L) {
        "Недостаточно свободного места для ${preset.title}. Нужно примерно ${"%.2f".format(preset.approximateBytes / 1_000_000_000.0)} ГБ плюс место для проверки файла."
    }

    val directory = File(context.filesDir, "models").apply { mkdirs() }
    val uniqueName = "${preset.fileName.removeSuffix(".gguf")}_${System.currentTimeMillis()}.gguf"
    val destination = File(directory, uniqueName)
    val partial = File(directory, "${uniqueName}.part")
    val canonicalUrl = "https://huggingface.co/${preset.repository}/resolve/main/${preset.fileName}"
    val urls = listOf(
        "$canonicalUrl?download=true",
        canonicalUrl,
        "https://huggingface.co/${preset.repository}/raw/main/${preset.fileName}"
    ).distinct()
    val attemptErrors = mutableListOf<String>()

    fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = URL(startUrl)
        repeat(10) {
            val connection = (currentUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 30_000
                readTimeout = 180_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "PhoenixRP/1.0 Android")
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = connection.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")
                    ?: run {
                        connection.disconnect()
                        throw java.io.IOException("Сервер вернул HTTP $code без адреса перенаправления.")
                    }
                val nextUrl = URL(currentUrl, location)
                if (nextUrl.protocol != "https") {
                    connection.disconnect()
                    throw java.io.IOException("Сервер попытался перенаправить загрузку на небезопасное соединение.")
                }
                connection.disconnect()
                currentUrl = nextUrl
            } else {
                return connection
            }
        }
        throw java.io.IOException("Слишком много перенаправлений при загрузке модели.")
    }

    for (downloadUrl in urls) {
        partial.delete()
        destination.delete()
        var connection: HttpURLConnection? = null
        try {
            connection = openFollowingRedirects(downloadUrl)
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                val responseDetails = runCatching {
                    (connection.errorStream ?: connection.inputStream)
                        .bufferedReader()
                        .use { it.readText().take(240) }
                }.getOrNull().orEmpty()
                val host = runCatching { URL(connection.url.toString()).host }
                    .getOrDefault("сервер")
                throw java.io.IOException(
                    "HTTP $responseCode от $host ${connection.responseMessage.orEmpty()}." +
                        if (responseDetails.isNotBlank()) " Ответ: $responseDetails" else ""
                )
            }

            val contentType = connection.contentType.orEmpty().lowercase()
            require(!contentType.contains("text/html") && !contentType.contains("application/json")) {
                "Сервер вернул не файл GGUF, а $contentType."
            }

            val total = connection.contentLengthLong.takeIf { it > 0 } ?: preset.approximateBytes
            var downloaded = 0L
            connection.inputStream.use { input ->
                partial.outputStream().buffered().use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        output.write(buffer, 0, count)
                        downloaded += count
                        if (downloaded % (4L * 1024 * 1024) < count) {
                            val value = (downloaded.toFloat() / total).coerceIn(0f, 0.99f)
                            withContext(Dispatchers.Main) { onProgress(value) }
                        }
                    }
                    output.flush()
                }
            }

            require(partial.length() >= (preset.approximateBytes * 0.98).toLong()) {
                "Загрузка прервалась: получено ${partial.length()} байт из ожидаемых примерно ${preset.approximateBytes}."
            }
            check(partial.renameTo(destination)) { "Не удалось сохранить загруженную модель." }

            val info = GgufModelInspector.inspect(destination)
            check(info.isGguf) { info.warning ?: "Файл не прошёл проверку формата GGUF." }
            withContext(Dispatchers.Main) { onProgress(1f) }
            return@withContext LocalModelEntity(
                UUID.randomUUID().toString(),
                "${preset.title} Q4_K_M",
                destination.absolutePath,
                info.sizeBytes
            )
        } catch (error: Exception) {
            partial.delete()
            destination.delete()
            attemptErrors += "${runCatching { URL(downloadUrl).host }.getOrDefault("сервер")}: ${error.message ?: error.javaClass.simpleName}"
        } finally {
            connection?.disconnect()
        }
    }

    throw IllegalStateException(
        "Не удалось загрузить ${preset.title}. Подробности: " +
            attemptErrors.joinToString(" | ").take(900)
    )
}
