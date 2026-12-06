package dev.cr1stalik.phoenixrp.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class FandomSearchResult(
    val title: String,
    val pageUrl: String,
    val snippet: String
)

data class FandomCharacterDraft(
    val name: String,
    val description: String,
    val appearance: String,
    val background: String,
    val speechStyle: String,
    val opening: String,
    val sourceUrl: String
)

/**
 * Поиск статей в выбранной вселенной Fandom через MediaWiki API.
 * Для поиска сначала указывается адрес конкретной wiki, чтобы результаты
 * не смешивались между разными вселенными.
 */
object FandomApiClient {
    suspend fun search(wikiUrl: String, query: String): Result<List<FandomSearchResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val host = validatedHost(wikiUrl)
                require(query.trim().length >= 2) { "Введи не менее двух символов для поиска." }
                val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
                val api = URL(
                    "https://$host/api.php?action=query&list=search&srsearch=$encoded&srlimit=10&format=json"
                )
                val root = requestJson(api)
                val items = root.getJSONObject("query").getJSONArray("search")
                (0 until items.length()).map { index ->
                    val item = items.getJSONObject(index)
                    val title = item.optString("title").trim()
                    val slug = URLEncoder.encode(title, StandardCharsets.UTF_8.name()).replace("+", "_")
                    FandomSearchResult(
                        title = title,
                        pageUrl = "https://$host/wiki/$slug",
                        snippet = item.optString("snippet")
                            .replace(Regex("<[^>]+>"), "")
                            .replace("&quot;", "\"")
                            .replace("&#039;", "'")
                            .replace("&amp;", "&")
                            .trim()
                    )
                }
            }
        }

    private fun validatedHost(wikiUrl: String): String {
        val parsed = URL(wikiUrl.trim().let {
            if (it.startsWith("https://")) it else "https://$it"
        })
        val host = parsed.host.lowercase()
        require(parsed.protocol == "https" && host.endsWith(".fandom.com") &&
            host.length > ".fandom.com".length) {
            "Укажи адрес конкретной wiki, например https://название.fandom.com."
        }
        return host
    }

    private fun requestJson(url: URL): JSONObject {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "PhoenixRP/1.0 (Android; Fandom importer)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            require(connection.responseCode in 200..299) {
                "Fandom вернул HTTP ${connection.responseCode}."
            }
            val body = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * Превращает обычный текст статьи в поля карточки.
 * Если в статье нет подходящего раздела, исходный текст не теряется:
 * он остаётся в биографии, а пользователь может поправить поля вручную.
 */
object FandomCharacterParser {
    fun parse(article: ImportedReference): FandomCharacterDraft {
        val text = article.text.trim()
        require(text.length >= 80) { "В статье недостаточно информации для создания персонажа." }

        val headings = Regex("(?m)^={2,6}\\s*(.+?)\\s*={2,6}\\s*$")
        val matches = headings.findAll(text).toList()
        val intro = (if (matches.isEmpty()) text else text.substring(0, matches.first().range.first))
            .cleanSection()
        val sections = matches.mapIndexed { index, match ->
            val start = match.range.last + 1
            val end = matches.getOrNull(index + 1)?.range?.first ?: text.length
            match.groupValues[1].trim().lowercase() to text.substring(start, end).cleanSection()
        }.filter { it.second.isNotBlank() }

        fun section(vararg keys: String): String =
            sections.firstOrNull { (heading, _) -> keys.any { heading.contains(it) } }
                ?.second.orEmpty()

        val personality = section("personality", "личность", "характер", "персональность")
        val appearance = section("appearance", "внешность", "дизайн")
        val biography = section("history", "biography", "история", "биография", "background", "прошлое")
        val speech = section("voice", "speech", "голос", "речь")

        val summary = intro.ifBlank { text.take(2_000).cleanSection() }
        val safeName = article.title.ifBlank { "Персонаж Fandom" }
        val description = listOfNotNull(
            summary.takeIf { it.isNotBlank() },
            personality.takeIf { it.isNotBlank() }
        ).joinToString("\n\n").take(8_000)

        val backgroundText = listOfNotNull(
            biography.takeIf { it.isNotBlank() },
            "Источник: ${article.sourceUrl}"
        ).joinToString("\n\n").ifBlank { "Источник: ${article.sourceUrl}" }

        return FandomCharacterDraft(
            name = safeName,
            description = description.ifBlank { "Персонаж импортирован из статьи Fandom. Проверь и дополни описание." },
            appearance = appearance.take(4_000),
            background = backgroundText.take(8_000),
            speechStyle = speech.take(2_000),
            opening = "Персонаж импортирован из Fandom. Отредактируй начальную сцену и начни свою историю.",
            sourceUrl = article.sourceUrl
        )
    }

    private fun String.cleanSection(): String {
        var cleaned = replace(Regex("(?s)<!--.*?-->"), " ")
            .replace(Regex("(?is)<ref[^>]*>.*?</ref>"), " ")
            .replace(Regex("(?is)<ref[^>]*/>"), " ")
            .replace(Regex("(?is)<br\\s*/?>"), "\n")
            .replace(Regex("(?is)</?(?:div|p|span|small|big|blockquote|ul|ol|li)[^>]*>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
        repeat(3) {
            cleaned = cleaned.replace(Regex("\\{\\{[^{}]*}}"), " ")
        }
        cleaned = cleaned
            .replace(Regex("\\[\\[([^\\]|]+)(?:\\|([^]]+))?]]")) {
                it.groups[2]?.value ?: it.groups[1]?.value.orEmpty()
            }
            .replace(Regex("\\[(?:https?://)?[^ ]+ ([^]]+)]"), "$1")
            .replace("'''", "")
            .replace("''", "")
            .replace(Regex("(?m)^\\s*(?:\\[\\[)?(?:Category|Категория):[^\\n]*$"), "")
            .replace(Regex("(?m)^\\s*[*#;:]+\\s*"), "")
        return cleaned.replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}
