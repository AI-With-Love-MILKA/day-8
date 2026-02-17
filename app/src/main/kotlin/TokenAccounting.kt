package ru.milka.ai.app

import kotlin.math.ceil
import kotlin.math.max

data class TokenMetrics(
    val currentRequestTokens: Int,
    val historyTokens: Int,
    val projectedTotalTokens: Int,
    val modelContextLimit: Int?,
    val remainingContextTokens: Int?,
    val overflowTokens: Int
) {
    val willOverflow: Boolean
        get() = overflowTokens > 0
}

data class ConversationUsageTotals(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val totalTokens: Int = 0
) {
    operator fun plus(usage: AgentUsage): ConversationUsageTotals {
        return ConversationUsageTotals(
            inputTokens = inputTokens + usage.inputTokens,
            outputTokens = outputTokens + usage.outputTokens,
            totalTokens = totalTokens + usage.totalTokens
        )
    }
}

data class ModelPricing(
    val inputCostPer1kTokens: Double,
    val outputCostPer1kTokens: Double
) {
    fun estimateTurnCost(usage: AgentUsage): Double {
        val inputCost = usage.inputTokens / 1_000.0 * inputCostPer1kTokens
        val outputCost = usage.outputTokens / 1_000.0 * outputCostPer1kTokens
        return inputCost + outputCost
    }

    fun estimateConversationCost(totals: ConversationUsageTotals): Double {
        val inputCost = totals.inputTokens / 1_000.0 * inputCostPer1kTokens
        val outputCost = totals.outputTokens / 1_000.0 * outputCostPer1kTokens
        return inputCost + outputCost
    }
}

class TokenEstimator(
    private val averageCharsPerToken: Int = 4,
    private val perMessageOverheadTokens: Int = 4,
    private val assistantPrimerTokens: Int = 2
) {
    fun analyze(
        conversation: List<ConversationMessage>,
        currentUserInput: String,
        maxOutputTokens: Int,
        modelContextLimit: Int?
    ): TokenMetrics {
        val currentRequestTokens = countTextTokens(currentUserInput)
        val historyTokens = estimateConversationTokens(conversation)
        val projectedTotalTokens = historyTokens + maxOutputTokens
        val overflowTokens = modelContextLimit?.let { max(projectedTotalTokens - it, 0) } ?: 0
        val remainingContextTokens = modelContextLimit?.let { max(it - projectedTotalTokens, 0) }

        return TokenMetrics(
            currentRequestTokens = currentRequestTokens,
            historyTokens = historyTokens,
            projectedTotalTokens = projectedTotalTokens,
            modelContextLimit = modelContextLimit,
            remainingContextTokens = remainingContextTokens,
            overflowTokens = overflowTokens
        )
    }

    fun estimateConversationTokens(messages: List<ConversationMessage>): Int {
        if (messages.isEmpty()) return 0
        return messages.sumOf(::estimateMessageTokens) + assistantPrimerTokens
    }

    fun countTextTokens(text: String): Int {
        if (text.isBlank()) return 0

        val chunks = TOKEN_CHUNK_REGEX.findAll(text).toList()
        if (chunks.isEmpty()) return 0

        return chunks.sumOf { match ->
            val value = match.value
            if (value.length == 1 && !value[0].isLetterOrDigit()) {
                1
            } else {
                max(1, ceil(value.length / averageCharsPerToken.toDouble()).toInt())
            }
        }
    }

    private fun estimateMessageTokens(message: ConversationMessage): Int {
        return perMessageOverheadTokens +
            countTextTokens(message.role) +
            countTextTokens(message.content)
    }

    private companion object {
        val TOKEN_CHUNK_REGEX = Regex("""[\p{L}\p{N}_]+|[^\s]""")
    }
}
