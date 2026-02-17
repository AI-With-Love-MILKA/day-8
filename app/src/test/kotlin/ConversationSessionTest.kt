package ru.milka.ai.app

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ConversationSessionTest {
    @Test
    fun `restores history after restart and continues dialog`() = runBlocking {
        val historyFile = kotlin.io.path.createTempFile(prefix = "agent-history-", suffix = ".json")
        val store = ConversationStore(historyFile)
        val firstSession = ConversationSession(store)

        val firstResponse = firstSession.respond("Меня зовут Миша") { history ->
            assertEquals(1, history.size)
            assertEquals("Меня зовут Миша", history.last().content)
            AgentResponse(
                text = "Приятно познакомиться, Миша.",
                usage = AgentUsage(5, 6, 11)
            )
        }

        assertEquals("Приятно познакомиться, Миша.", firstResponse.text)
        assertEquals(2, firstSession.history().size)
        assertNotNull(firstResponse.tokenMetrics)
        assertTrue(firstResponse.tokenMetrics.historyTokens >= firstResponse.tokenMetrics.currentRequestTokens)

        val restartedSession = ConversationSession(store)
        assertEquals(2, restartedSession.history().size)
        assertEquals("Меня зовут Миша", restartedSession.history()[0].content)
        assertEquals("Приятно познакомиться, Миша.", restartedSession.history()[1].content)

        val secondResponse = restartedSession.respond("Как меня зовут?") { history ->
            assertEquals(3, history.size)
            assertEquals("Меня зовут Миша", history[0].content)
            assertEquals("Приятно познакомиться, Миша.", history[1].content)
            assertEquals("Как меня зовут?", history[2].content)
            AgentResponse(
                text = "Тебя зовут Миша.",
                usage = AgentUsage(8, 5, 13)
            )
        }

        assertEquals("Тебя зовут Миша.", secondResponse.text)
        assertEquals(4, restartedSession.history().size)
        assertTrue(store.load().any { it.content == "Тебя зовут Миша." })
        assertNotNull(secondResponse.tokenMetrics)
        assertTrue(secondResponse.tokenMetrics.historyTokens > firstResponse.tokenMetrics.historyTokens)
    }

    @Test
    fun `returns local overflow error before calling responder`() = runBlocking {
        val historyFile = kotlin.io.path.createTempFile(prefix = "agent-history-overflow-", suffix = ".json")
        val store = ConversationStore(historyFile)
        val session = ConversationSession(
            store = store,
            tokenEstimator = TokenEstimator(),
            maxOutputTokens = 50,
            modelContextLimit = 80
        )

        var responderCalls = 0
        val response = session.respond("Очень длинный запрос ".repeat(40)) {
            responderCalls++
            AgentResponse(
                text = "Этот ответ не должен появиться",
                usage = AgentUsage(1, 1, 2)
            )
        }

        assertEquals(0, responderCalls)
        assertTrue(response.text.contains("Ошибка: история диалога не помещается"))
        assertNotNull(response.tokenMetrics)
        assertTrue(response.tokenMetrics.willOverflow)
        assertTrue(response.tokenMetrics.overflowTokens > 0)
        assertFalse(store.load().any { it.role == "assistant" })
    }

    @Test
    fun `token estimator shows history growth across dialog`() {
        val estimator = TokenEstimator()
        val firstTurn = estimator.analyze(
            conversation = listOf(ConversationMessage(role = "user", content = "Привет")),
            currentUserInput = "Привет",
            maxOutputTokens = 100,
            modelContextLimit = 500
        )
        val secondTurn = estimator.analyze(
            conversation = listOf(
                ConversationMessage(role = "user", content = "Привет"),
                ConversationMessage(role = "assistant", content = "Привет, чем помочь?"),
                ConversationMessage(role = "user", content = "Напомни, как тебя зовут?")
            ),
            currentUserInput = "Напомни, как тебя зовут?",
            maxOutputTokens = 100,
            modelContextLimit = 500
        )

        assertTrue(secondTurn.historyTokens > firstTurn.historyTokens)
        assertTrue(secondTurn.projectedTotalTokens > firstTurn.projectedTotalTokens)
    }
}
