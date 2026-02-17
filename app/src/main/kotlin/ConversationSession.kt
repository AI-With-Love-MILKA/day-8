package ru.milka.ai.app

class ConversationSession(
    private val store: ConversationStore,
    initialMessages: List<ConversationMessage> = store.load(),
    private val tokenEstimator: TokenEstimator = TokenEstimator(),
    private val maxOutputTokens: Int = 600,
    private val modelContextLimit: Int? = null
) {
    private val messages = initialMessages.toMutableList()

    fun history(): List<ConversationMessage> = messages.toList()

    suspend fun respond(
        userInput: String,
        responder: suspend (List<ConversationMessage>) -> AgentResponse
    ): AgentResponse {
        val candidateHistory = messages + ConversationMessage(role = "user", content = userInput)
        val tokenMetrics = tokenEstimator.analyze(
            conversation = candidateHistory,
            currentUserInput = userInput,
            maxOutputTokens = maxOutputTokens,
            modelContextLimit = modelContextLimit
        )

        if (tokenMetrics.willOverflow) {
            return AgentResponse(
                text = buildString {
                    append("Ошибка: история диалога не помещается в контекст модели.")
                    modelContextLimit?.let {
                        append(" limit=")
                        append(it)
                    }
                    append(", projected=")
                    append(tokenMetrics.projectedTotalTokens)
                    append(", overflow=")
                    append(tokenMetrics.overflowTokens)
                    append(". Сократите историю, суммаризуйте её или выберите модель с большим окном контекста.")
                },
                usage = AgentUsage(0, 0, 0),
                tokenMetrics = tokenMetrics
            )
        }

        val response = responder(candidateHistory).copy(tokenMetrics = tokenMetrics)

        messages += ConversationMessage(role = "user", content = userInput)
        messages += ConversationMessage(role = "assistant", content = response.text)
        store.save(messages)
        return response
    }
}
