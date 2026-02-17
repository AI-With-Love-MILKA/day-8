package ru.milka.ai.app

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.max

data class ConversationMessage(
    val role: String,
    val content: String
)

data class AgentUsage(
    val inputTokens: Int,
    val outputTokens: Int,
    val totalTokens: Int
)

data class AgentResponse(
    val text: String,
    val usage: AgentUsage,
    val tokenMetrics: TokenMetrics? = null
)

class OpenAIAgent(
    private val client: HttpClient,
    private val apiKey: String,
    private val model: String,
    private val baseUrl: String = "https://api.openai.com/v1",
    private val maxOutputTokens: Int = 600
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun respond(messages: List<ConversationMessage>): AgentResponse {
        val requestJson = buildJsonObject {
            put("model", model)
            put("input", buildJsonArray {
                for (message in messages) {
                    add(buildJsonObject {
                        put("role", message.role)
                        put("content", message.content)
                    })
                }
            })
            put("max_output_tokens", maxOutputTokens)
        }

        val responseText = client.post("$baseUrl/responses") {
            header(HttpHeaders.Authorization, "Bearer $apiKey")
            contentType(ContentType.Application.Json)
            setBody(requestJson.toString())
        }.bodyAsText()

        return parseResponse(responseText)
    }

    private fun parseResponse(responseText: String): AgentResponse {
        val root = runCatching { json.parseToJsonElement(responseText).jsonObject }
            .getOrElse {
                return AgentResponse(
                    text = "Ошибка: не удалось распарсить JSON ответа API.",
                    usage = AgentUsage(0, 0, 0)
                )
            }

        val errorMessage = extractTextValue((root["error"] as? JsonObject)?.get("message"))
        val outputText = parseOutputText(root).ifBlank {
            if (!errorMessage.isNullOrBlank()) {
                "Ошибка API: $errorMessage"
            } else {
                "Ошибка: API не вернул текстовый ответ."
            }
        }

        val usageObj = root["usage"] as? JsonObject
        val inputTokens = numberField(usageObj, "input_tokens") ?: numberField(usageObj, "prompt_tokens") ?: 0
        val outputTokens = numberField(usageObj, "output_tokens") ?: numberField(usageObj, "completion_tokens") ?: 0
        val totalTokens = numberField(usageObj, "total_tokens") ?: (inputTokens + outputTokens)

        return AgentResponse(
            text = outputText,
            usage = AgentUsage(
                inputTokens = max(inputTokens, 0),
                outputTokens = max(outputTokens, 0),
                totalTokens = max(totalTokens, 0)
            )
        )
    }

    private fun parseOutputText(root: JsonObject): String {
        val topLevelOutputText = extractTextValue(root["output_text"])
        if (!topLevelOutputText.isNullOrBlank()) return topLevelOutputText

        return buildString {
            val output = root["output"]?.jsonArray ?: return@buildString
            for (item in output) {
                val obj = item as? JsonObject ?: continue
                val itemType = extractTextValue(obj["type"])
                if (itemType == "output_text") {
                    append(extractTextValue(obj["text"]).orEmpty())
                    continue
                }

                if (itemType != "message") continue
                val contentArr = obj["content"]?.jsonArray ?: continue
                for (contentItem in contentArr) {
                    val contentObj = contentItem as? JsonObject ?: continue
                    val contentType = extractTextValue(contentObj["type"])
                    if (contentType == "output_text" || contentType == "text") {
                        val text = extractTextValue(contentObj["text"])
                            ?: extractTextValue(contentObj["value"])
                        append(text.orEmpty())
                    }
                }
            }
        }
    }

    private fun numberField(obj: JsonObject?, key: String): Int? {
        return obj?.get(key)?.jsonPrimitive?.intOrNull
    }

    private fun extractTextValue(element: JsonElement?): String? {
        if (element == null) return null
        return when (element) {
            is JsonObject -> extractTextValue(element["value"])
            else -> runCatching { element.jsonPrimitive.contentOrNull }.getOrNull()
        }
    }
}
