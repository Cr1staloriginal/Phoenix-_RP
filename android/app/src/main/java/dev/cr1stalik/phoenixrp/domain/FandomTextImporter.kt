package dev.cr1stalik.phoenixrp.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class ImportedReference(val title: String, val sourceUrl: String, val text: String)

object FandomTextImporter {
    fun fromPastedText(title: String, sourceUrl: String, text: String): Result<ImportedReference> {
        val clean = text.trim()
        if (clean.length < 80) {
            return Result.failure(IllegalArgumentException("Добавь больше текста статьи (минимум 80 символов)."))
        }
        if (sourceUrl.isNotBlank()) {
            val parsed = runCatching { URL(sourceUrl) }.getOrNull()
            if (parsed == null || parsed.protocol != "https" ||
                !parsed.host.lowercase().let { it.endsWith(".fandom.com") && it.length > ".fandom.com".length }) {
                return Result.failure(IllegalArgumentException("Поддерживаются только HTTPS-ссылки на *.fandom.com."))
            }
        }
        return Result.success(
            ImportedReference(title.ifBlank { "Материал Fandom" }, sourceUrl, clean.take(MAX_ARTICLE_LENGTH))
        )
    }

    suspend fun fetchFromUrl(sourceUrl: String): Result<ImportedReference> = withContext(Dispatchers.IO) {
        runCatching {
            val articleUrl = URL(sourceUrl.trim())
            val host = articleUrl.host.lowercase()
            require(articleUrl.protocol == "https" && host.endsWith(".fandom.com") &&
                host.length > ".fandom.com".length) {
                "Поддерживаются только HTTPS-ссылки на *.fandom.com."
            }
            require(articleUrl.path.startsWith("/wiki/")) {
                "Открой страницу статьи Fandom вида /wiki/Название."
            }
            val pageTitle = articleUrl.path.removePrefix("/wiki/").substringBefore('/').replace('_', ' ')
            require(pageTitle.isNotBlank()) { "Не удалось определить название статьи из ссылки." }

            val encodedTitle = URLEncoder.encode(pageTitle, StandardCharsets.UTF_8.name())
            val apiUrl = URL(
                "https://$host/api.php?action=parse&page=$encodedTitle&prop=wikitext&format=json"
            )
            val connection = (apiUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 25_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "PhoenixRP/1.0 (Android; Fandom article importer)")
                setRequestProperty("Accept", "application/json")
            }
            try {
                require(connection.responseCode in 200..299) {
                    "Fandom вернул HTTP ${connection.responseCode}."
                }
                val response = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                val root = JSONObject(response)
                val parse = root.optJSONObject("parse")
                    ?: error(root.optJSONObject("error")?.optString("info") ?: "Fandom не вернул статью.")
                val wikitext = parse.optJSONObject("wikitext")?.optString("*").orEmpty()
                require(wikitext.length >= 80) {
                    "Fandom не вернул достаточно текста статьи. Попробуй другую страницу."
                }
                val title = parse.optString("title", pageTitle)
                ImportedReference(title, articleUrl.toString(), wikitext.take(MAX_ARTICLE_LENGTH))
            } finally {
                connection.disconnect()
            }
        }
    }

    private const val MAX_ARTICLE_LENGTH = 100_000
}
