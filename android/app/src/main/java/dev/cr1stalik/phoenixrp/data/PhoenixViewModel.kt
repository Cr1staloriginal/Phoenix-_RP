package dev.cr1stalik.phoenixrp.data
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.cr1stalik.phoenixrp.domain.LlamaCppEngine
import dev.cr1stalik.phoenixrp.domain.LocalInferenceEngine
import dev.cr1stalik.phoenixrp.domain.RpInferenceRequest
import dev.cr1stalik.phoenixrp.domain.RpPromptBuilder
import dev.cr1stalik.phoenixrp.domain.FandomCharacterDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.UUID
data class ChatGenerationState(val isGenerating: Boolean = false, val error: String? = null)

class PhoenixViewModel(application: Application) : AndroidViewModel(application) {
 private val dao = PhoenixDatabase.getInstance(application).phoenixDao()
 private val preferences = application.getSharedPreferences("phoenix_models", Application.MODE_PRIVATE)
 private val inferenceEngine: LocalInferenceEngine = LlamaCppEngine()
 private val _activeModelId = MutableStateFlow(preferences.getString("active_model_id", null))
 val activeModelId = _activeModelId.asStateFlow()
 private val _generationStates = MutableStateFlow<Map<String, ChatGenerationState>>(emptyMap())
 val stories = dao.observeStories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
 val characters = dao.observeAllCharacters().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
 val models = dao.observeModels().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
 init { ensureDefaultStory(); importLegacyPreferences() }
 private fun ensureDefaultStory() { viewModelScope.launch { dao.ensureStory(RpStoryEntity("default", "Моя первая история", "Личная RP-вселенная")) } }
 fun createStory(title: String, description: String = "") { if (title.isBlank()) return; viewModelScope.launch { dao.insertStory(RpStoryEntity(UUID.randomUUID().toString(), title.trim(), description.trim())) } }
 fun deleteStory(id: String) { if (id == "default") return; viewModelScope.launch { dao.deleteStoryAndContent(id) } }
 fun characters(storyId: String): Flow<List<RpCharacterEntity>> = dao.observeCharacters(storyId)
 fun messages(characterId: String): Flow<List<RpMessageEntity>> = dao.observeMessages(characterId)
 fun memories(storyId: String): Flow<List<RpMemoryEntity>> = dao.observeMemories(storyId)
 fun generationState(characterId: String): Flow<ChatGenerationState> =
  _generationStates.map { it[characterId] ?: ChatGenerationState() }.distinctUntilChanged()
 fun setActiveModel(modelId: String) {
  _activeModelId.value = modelId
  preferences.edit().putString("active_model_id", modelId).apply()
 }
 fun createCharacter(storyId: String, name: String, description: String, appearance: String, background: String, speechStyle: String, opening: String) {
  if (name.isBlank()) return
  viewModelScope.launch {
   val id = UUID.randomUUID().toString(); val first = opening.trim().ifBlank { "Персонаж ждёт твоего первого слова." }
   dao.insertCharacter(RpCharacterEntity(id, name.trim(), description.trim(), first, storyId = storyId, appearance = appearance.trim(), background = background.trim(), speechStyle = speechStyle.trim()))
   dao.insertMessage(RpMessageEntity(UUID.randomUUID().toString(), id, false, first))
  }
 }
 fun importCharactersJson(storyId: String, raw: String, onResult: (Boolean, String) -> Unit) {
  viewModelScope.launch {
   val result = runCatching {
    val parsed = JSONTokener(raw).nextValue()
    val items = when (parsed) {
     is JSONArray -> (0 until parsed.length()).map { parsed.getJSONObject(it) }
     is JSONObject -> listOf(parsed)
     else -> error("Ожидается JSON-объект или массив объектов.")
    }
    require(items.isNotEmpty()) { "В JSON нет персонажей." }
    val validated = items.map { item ->
     val name = item.optString("name").trim()
     require(name.isNotBlank()) { "У каждого персонажа должно быть поле name." }
     CharacterImportData(
      name, item.optString("description"), item.optString("appearance"),
      item.optString("background"), item.optString("speechStyle"),
      item.optString("opening").ifBlank { "Персонаж ждёт твоего первого слова." }
     )
    }
    val imported = validated.map { item ->
     RpCharacterEntity(
      UUID.randomUUID().toString(), item.name, item.description, item.opening,
      storyId = storyId, appearance = item.appearance,
      background = item.background, speechStyle = item.speechStyle
     )
    }
    val openings = imported.map { RpMessageEntity(UUID.randomUUID().toString(), it.id, false, it.opening) }
    dao.insertImportedCharacters(imported, openings)
    validated.size
   }
   result.fold(
    { onResult(true, "Импортировано персонажей: $it") },
    { onResult(false, it.message ?: "Ошибка импорта JSON") }
   )
  }
 }
 private data class CharacterImportData(
  val name: String, val description: String, val appearance: String,
  val background: String, val speechStyle: String, val opening: String
 )

 fun importFandomCharacter(storyId: String, draft: FandomCharacterDraft, onResult: (Boolean, String) -> Unit) {
  viewModelScope.launch {
   runCatching {
    val id = UUID.randomUUID().toString()
    val character = RpCharacterEntity(
     id, draft.name, draft.description, draft.opening,
     storyId = storyId, appearance = draft.appearance,
     background = draft.background, speechStyle = draft.speechStyle
    )
    val opening = RpMessageEntity(UUID.randomUUID().toString(), id, false, draft.opening)
    dao.insertImportedCharacters(listOf(character), listOf(opening))
   }.onSuccess {
    onResult(true, "Персонаж «${draft.name}» импортирован в текущую историю.")
   }.onFailure {
    onResult(false, it.message ?: "Не удалось сохранить персонажа.")
   }
  }
 }
 fun updateCharacter(character: RpCharacterEntity) { viewModelScope.launch { dao.insertCharacter(character) } }
 fun deleteCharacter(id: String) { viewModelScope.launch { dao.deleteMessages(id); dao.deleteMemoriesForCharacter(id); dao.deleteCharacter(id) } }
 fun sendMessage(character: RpCharacterEntity, text: String) {
  val clean = text.trim()
  if (clean.isBlank()) return
  if (_generationStates.value[character.id]?.isGenerating == true) return
  _generationStates.update { it + (character.id to ChatGenerationState(isGenerating = true)) }
  viewModelScope.launch {
   try {
    val availableModels = dao.observeModels().first()
    val selectedModel = availableModels.firstOrNull { it.id == _activeModelId.value }
     ?: availableModels.firstOrNull()?.also { setActiveModel(it.id) }
     ?: error("Сначала импортируй GGUF-модель в разделе «Модели».")
    check(File(selectedModel.filePath).isFile) { "Файл активной модели не найден. Импортируй модель заново." }
    check(inferenceEngine.isAvailable) { "Нативный движок llama.cpp недоступен в этой сборке Android." }
    dao.insertMessage(RpMessageEntity(UUID.randomUUID().toString(), character.id, true, clean))
    val request = buildInferenceRequest(character)
    val answer = inferenceEngine.generate(selectedModel.filePath, request, 192).getOrThrow()
    dao.insertMessage(RpMessageEntity(UUID.randomUUID().toString(), character.id, false, answer))
    _generationStates.update { it + (character.id to ChatGenerationState()) }
   } catch (cancelled: CancellationException) {
    throw cancelled
   } catch (error: Throwable) {
    _generationStates.update {
     it + (character.id to ChatGenerationState(error = error.message ?: "Не удалось получить ответ от модели."))
    }
   }
  }
 }

 suspend fun buildInferenceRequest(character: RpCharacterEntity): RpInferenceRequest {
  val savedMemories = dao.observeMemories(character.storyId).first()
  val conversation = dao.observeMessages(character.id).first()
  val story = dao.getStory(character.storyId)
  val lore = story?.let {
   if (it.description.isBlank()) it.title else it.title + "\n" + it.description
  } ?: ""
  return RpPromptBuilder.build(
   character = character,
   memories = savedMemories,
   history = conversation,
   storyDescription = lore
  )
 }
 fun deleteMemory(id: String) { viewModelScope.launch { dao.deleteMemory(id) } }
 fun addMemory(storyId: String, characterId: String?, content: String, source: String = "manual") {
  if (content.isBlank()) return
  viewModelScope.launch { dao.insertMemory(RpMemoryEntity(UUID.randomUUID().toString(), storyId, characterId, content.trim(), source)) }
 }
 fun addModel(model: LocalModelEntity) {
  viewModelScope.launch {
   dao.insertModel(model)
   setActiveModel(model.id)
  }
 }
 fun deleteModel(model: LocalModelEntity) {
  viewModelScope.launch {
   val wasActive = _activeModelId.value == model.id
   withContext(Dispatchers.IO) {
    if (wasActive) inferenceEngine.unload()
    runCatching { File(model.filePath).delete() }
   }
   dao.deleteModel(model.id)
   if (wasActive) {
    val fallback = dao.observeModels().first().firstOrNull()
    if (fallback == null) {
     _activeModelId.value = null
     preferences.edit().remove("active_model_id").apply()
    } else setActiveModel(fallback.id)
   }
  }
 }
 override fun onCleared() {
  inferenceEngine.unload()
  super.onCleared()
 }
 private fun importLegacyPreferences() {
  viewModelScope.launch {
   val prefs = getApplication<Application>().getSharedPreferences("phoenix_rp", Application.MODE_PRIVATE)
   if (prefs.getBoolean("room_migration_complete", false)) return@launch
   val ids = mutableListOf<String>()
   try {
    val array = JSONArray(prefs.getString("characters", "[]") ?: "[]")
    for (i in 0 until array.length()) {
     val item = array.getJSONObject(i); val id = item.optString("id").ifBlank { UUID.randomUUID().toString() }; ids += id
     dao.insertCharacter(RpCharacterEntity(id, item.optString("name", "Персонаж"), item.optString("description"), item.optString("opening")))
    }
   } catch (_: Exception) { }
   ids.forEach { id -> try {
    val array = JSONArray(prefs.getString("messages_$id", "[]") ?: "[]")
    for (i in 0 until array.length()) { val item = array.getJSONObject(i); dao.insertMessage(RpMessageEntity(UUID.randomUUID().toString(), id, item.optBoolean("user"), item.optString("text"))) }
   } catch (_: Exception) { } }
   prefs.edit().putBoolean("room_migration_complete", true).apply()
  }
 }
}
