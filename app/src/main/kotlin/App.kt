package ru.milka.ai.app

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import java.nio.file.Paths
import kotlin.concurrent.thread

suspend fun main() {
    val apiKey = System.getenv("OPENAI_API_KEY")
    val model = System.getenv("OPENAI_MODEL") ?: "gpt-4.1-mini"
    val baseUrl = System.getenv("OPENAI_BASE_URL") ?: "https://api.openai.com/v1"
    val maxOutputTokens = System.getenv("OPENAI_MAX_OUTPUT_TOKENS")?.toIntOrNull() ?: 600
    val modelContextLimit = System.getenv("OPENAI_MODEL_CONTEXT_LIMIT")?.toIntOrNull()
    val pricing = readPricing()
    val historyPath = Paths.get(
        System.getenv("AGENT_HISTORY_FILE") ?: "build/agent-history/messages.json"
    )

    val client = HttpClient(CIO)
    val conversationStore = ConversationStore(historyPath)
    val tokenEstimator = TokenEstimator()
    val session = ConversationSession(
        store = conversationStore,
        tokenEstimator = tokenEstimator,
        maxOutputTokens = maxOutputTokens,
        modelContextLimit = modelContextLimit
    )
    val agent = apiKey?.let {
        OpenAIAgent(
            client = client,
            apiKey = it,
            model = model,
            baseUrl = baseUrl,
            maxOutputTokens = maxOutputTokens
        )
    }

    try {
        println("Простой CLI-агент")
        println("Модель: $model")
        println("Base URL: $baseUrl")
        println("max_output_tokens: $maxOutputTokens")
        println("Лимит контекста: ${modelContextLimit ?: "не задан"}")
        println("Файл истории: $historyPath")
        println("Восстановлено сообщений: ${session.history().size}")
        println("Команда /demo-tokens печатает сравнение короткого, длинного и переполненного диалога.")
        if (apiKey == null) {
            println("OPENAI_API_KEY не задан: доступен только /demo-tokens и локальный анализ токенов.")
        }
        println("Введите запрос. Для выхода введите 'exit'.")
        println()

        var totals = ConversationUsageTotals()

        while (true) {
            print("Вы > ")
            val input = readlnOrNull()?.trim().orEmpty()
            if (input.equals("exit", ignoreCase = true)) break
            if (input.isBlank()) continue
            if (input == "/demo-tokens") {
                println()
                println(
                    TokenDemo(
                        estimator = tokenEstimator,
                        maxOutputTokens = maxOutputTokens,
                        modelContextLimit = modelContextLimit ?: 1_024,
                        pricing = pricing
                    ).render()
                )
                println()
                continue
            }
            if (apiKey == null) {
                println()
                println("Агент > Ошибка: задайте OPENAI_API_KEY для реальных запросов к модели.")
                println()
                continue
            }

            val loader = ConsoleLoader("Агент думает")
            val response = try {
                session.respond(input) { messages ->
                    checkNotNull(agent).respond(messages)
                }
            } finally {
                loader.stop()
            }

            totals += response.usage

            println()
            println("Агент > ${response.text}")
            println("Токены: input=${response.usage.inputTokens}, output=${response.usage.outputTokens}, total=${response.usage.totalTokens}")
            response.tokenMetrics?.let { metrics ->
                println(
                    "Оценка контекста: request=${metrics.currentRequestTokens}, history=${metrics.historyTokens}, " +
                        "projected=${metrics.projectedTotalTokens}, remaining=${metrics.remainingContextTokens ?: "n/a"}"
                )
                if (metrics.willOverflow) {
                    println("Переполнение контекста: +${metrics.overflowTokens} токенов сверх лимита")
                }
            }
            println("Накопительно: input=${totals.inputTokens}, output=${totals.outputTokens}, total=${totals.totalTokens}")
            pricing?.let {
                val turnCost = it.estimateTurnCost(response.usage)
                val totalCost = it.estimateConversationCost(totals)
                println("Стоимость: turn=${"%.4f".format(turnCost)}, total=${"%.4f".format(totalCost)}")
            }
            println()
        }
    } finally {
        client.close()
    }
}

private fun readPricing(): ModelPricing? {
    val inputCost = System.getenv("OPENAI_INPUT_COST_PER_1K_TOKENS")?.toDoubleOrNull()
    val outputCost = System.getenv("OPENAI_OUTPUT_COST_PER_1K_TOKENS")?.toDoubleOrNull()
    if (inputCost == null || outputCost == null) return null
    return ModelPricing(
        inputCostPer1kTokens = inputCost,
        outputCostPer1kTokens = outputCost
    )
}

private class ConsoleLoader(private val label: String) {
    private val interactive = System.console() != null

    @Volatile
    private var active = true

    private val frames = listOf(
        "⠁",
        "⠂",
        "⠄",
        "⡀",
        "⢀",
        "⠠",
        "⠐",
        "⠈"
    )

    private val messages = listOf(
        "собирает мысли",
        "смотрит в контекст",
        "формулирует ответ",
        "почти готов"
    )

    private val worker = if (interactive) {
        thread(start = true, isDaemon = true, name = "cli-loader") {
            var frameIndex = 0
            var messageIndex = 0
            while (active) {
                val frame = frames[frameIndex % frames.size]
                val message = messages[messageIndex % messages.size]
                print("\r$frame $label: $message   ")
                Thread.sleep(110)
                frameIndex++
                if (frameIndex % 8 == 0) {
                    messageIndex++
                }
            }
        }
    } else {
        println("$label...")
        null
    }

    fun stop() {
        active = false
        worker?.join()
        if (interactive) {
            print("\r✓ $label: ответ получен        \n")
        } else {
            println("$label: ответ получен")
        }
    }
}
