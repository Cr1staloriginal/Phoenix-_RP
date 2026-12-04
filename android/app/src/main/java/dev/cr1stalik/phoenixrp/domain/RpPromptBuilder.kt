package dev.cr1stalik.phoenixrp.domain

import dev.cr1stalik.phoenixrp.data.RpCharacterEntity
import dev.cr1stalik.phoenixrp.data.RpMemoryEntity
import dev.cr1stalik.phoenixrp.data.RpMessageEntity

data class RpInferenceRequest(
    val systemPrompt: String,
    /** true = user message, false = character message */
    val conversation: List<Pair<Boolean, String>>
)

object RpPromptBuilder {
    fun build(
        character: RpCharacterEntity,
        memories: List<RpMemoryEntity>,
        history: List<RpMessageEntity>,
        maxHistoryMessages: Int = 24,
        maxMemoryCharacters: Int = 8_000,
        storyDescription: String = ""
    ): RpInferenceRequest {
        val relevantMemories = memories
            .filter { it.characterId == null || it.characterId == character.id }
            .sortedByDescending { it.createdAt }

        val memoryText = buildString {
            var remaining = maxMemoryCharacters.coerceAtLeast(0)
            for (memory in relevantMemories) {
                if (remaining <= 0) break
                val entry = memory.content.trim()
                if (entry.isEmpty()) continue
                val prefix = if (isEmpty()) "- " else "\n- "
                val available = (remaining - prefix.length).coerceAtLeast(0)
                if (available == 0) break
                val clipped = entry.take(available)
                append(prefix).append(clipped)
                remaining -= prefix.length + clipped.length
            }
        }.ifBlank { "Пока нет сохранённых воспоминаний." }

        val systemPrompt = buildString {
            append("Ты отыгрываешь персонажа «").append(character.name).append("» в текстовой RP-истории.\n")
            append("Оставайся в роли и соблюдай заданный характер, биографию и знания персонажа. ")
            append("Не выдумывай факты о мире, если они не следуют из контекста. ")
            append("Не управляй действиями, репликами и мыслями пользователя. ")
            append("Не пересказывай правила отыгрыша — просто продолжай сцену естественно.\n\n")
            append("Описание мира и истории:\n").append(storyDescription.ifBlank { "Не указано." })
            append("\n\nХарактер и личность:\n").append(character.description.ifBlank { "Не указано." })
            append("\n\nВнешность:\n").append(character.appearance.ifBlank { "Не указана." })
            append("\n\nБиография и прошлое:\n").append(character.background.ifBlank { "Не указаны." })
            append("\n\nМанера речи:\n").append(character.speechStyle.ifBlank { "Естественная, соответствующая характеру." })
            append("\n\nНачальная сцена:\n").append(character.opening.ifBlank { "Сцена ещё не задана." })
            append("\n\nВажный контекст и долгосрочная память (сначала более новые записи):\n").append(memoryText)
        }

        val conversation = history
            .sortedBy { it.createdAt }
            .takeLast(maxHistoryMessages.coerceAtLeast(1))
            .map { it.fromUser to it.text }

        return RpInferenceRequest(systemPrompt, conversation)
    }
}
