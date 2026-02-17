package ru.milka.ai.app

class TokenDemo(
    private val estimator: TokenEstimator,
    private val maxOutputTokens: Int,
    private val modelContextLimit: Int,
    private val pricing: ModelPricing?
) {
    fun render(): String {
        val sections = listOf(
            renderScenario(
                title = "Короткий диалог",
                turns = listOf(
                    "Привет! Кто ты?",
                    "Напомни в двух словах, что мы обсуждали?"
                )
            ),
            renderScenario(
                title = "Длинный диалог",
                turns = List(10) { index ->
                    buildString {
                        append("Шаг ")
                        append(index + 1)
                        append(". Сохрани детали: меня зовут Миша, я делаю Kotlin CLI-агента, ")
                        append("мы обсуждаем хранение истории, токены, стоимость и лимиты контекста. ")
                        append("Дай следующий совет и не теряй предыдущие детали.")
                    }
                }
            ),
            renderScenario(
                title = "Переполнение лимита",
                turns = List(8) { index ->
                    buildString {
                        append("Перегружающий запрос ")
                        append(index + 1)
                        append(": ")
                        repeat(25) {
                            append("повтори все предыдущие детали и добавь ещё одно длинное пояснение про токены, историю, стоимость и контекст. ")
                        }
                    }
                }
            )
        )

        return sections.joinToString(separator = "\n\n")
    }

    private fun renderScenario(title: String, turns: List<String>): String {
        val lines = mutableListOf<String>()
        val history = mutableListOf<ConversationMessage>()
        var totals = ConversationUsageTotals()

        lines += "=== $title ==="

        turns.forEachIndexed { index, turn ->
            val outbound = history + ConversationMessage(role = "user", content = turn)
            val metrics = estimator.analyze(
                conversation = outbound,
                currentUserInput = turn,
                maxOutputTokens = maxOutputTokens,
                modelContextLimit = modelContextLimit
            )

            if (metrics.willOverflow) {
                lines += formatOverflow(index + 1, metrics)
                lines += "Что ломается: агент больше не может отправить весь диалог в модель целиком. Нужны тримминг, суммаризация или модель с большим контекстом."
                return lines.joinToString(separator = "\n")
            }

            val mockedUsage = AgentUsage(
                inputTokens = metrics.historyTokens,
                outputTokens = minOf(maxOutputTokens / 5, 120),
                totalTokens = metrics.historyTokens + minOf(maxOutputTokens / 5, 120)
            )
            totals += mockedUsage

            val turnCost = pricing?.estimateTurnCost(mockedUsage)
            val totalCost = pricing?.estimateConversationCost(totals)

            lines += buildString {
                append("Ход ")
                append(index + 1)
                append(": request=")
                append(metrics.currentRequestTokens)
                append(", history=")
                append(metrics.historyTokens)
                append(", response~=")
                append(mockedUsage.outputTokens)
                append(", cumulative=")
                append(totals.totalTokens)
                append(", remaining=")
                append(metrics.remainingContextTokens ?: "n/a")
                if (turnCost != null && totalCost != null) {
                    append(", turnCost=")
                    append("%.4f".format(turnCost))
                    append(", totalCost=")
                    append("%.4f".format(totalCost))
                }
            }

            history += ConversationMessage(role = "user", content = turn)
            history += ConversationMessage(
                role = "assistant",
                content = "Ответ $index: помню историю, но каждый новый ход делает запрос дороже из-за повторной отправки всего контекста."
            )
        }

        lines += "Итог: диалог поместился в лимит. Цена и число токенов растут, потому что каждый ход повторно отправляет всю историю."
        return lines.joinToString(separator = "\n")
    }

    private fun formatOverflow(step: Int, metrics: TokenMetrics): String {
        return buildString {
            append("Ход ")
            append(step)
            append(": request=")
            append(metrics.currentRequestTokens)
            append(", history=")
            append(metrics.historyTokens)
            append(", projected=")
            append(metrics.projectedTotalTokens)
            append(", limit=")
            append(metrics.modelContextLimit)
            append(", overflow=")
            append(metrics.overflowTokens)
        }
    }
}
