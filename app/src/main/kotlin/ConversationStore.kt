package ru.milka.ai.app

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

@Serializable
private data class StoredConversationMessage(
    val role: String,
    val content: String
)

class ConversationStore(
    private val filePath: Path,
    private val json: Json = Json { ignoreUnknownKeys = true; prettyPrint = true }
) {
    fun load(): List<ConversationMessage> {
        if (!Files.exists(filePath)) return emptyList()

        val payload = Files.readString(filePath)
        if (payload.isBlank()) return emptyList()

        return runCatching {
            json.decodeFromString<List<StoredConversationMessage>>(payload)
                .map { ConversationMessage(role = it.role, content = it.content) }
        }.getOrDefault(emptyList())
    }

    fun save(messages: List<ConversationMessage>) {
        val parent = filePath.parent
        if (parent != null) {
            Files.createDirectories(parent)
        }

        val payload = json.encodeToString(
            messages.map { StoredConversationMessage(role = it.role, content = it.content) }
        )
        Files.writeString(filePath, payload)
    }
}
