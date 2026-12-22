package com.antigravity.remote.state

import com.antigravity.remote.model.*
import com.antigravity.remote.service.ConversationServiceClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class QuestionTest {
    private val snapshot = """{"stepIndex":272,"trajectoryId":"traj","status":"waiting","questions":[
        {"question":"Single","options":[{"id":"x","text":"First"},{"id":"y","text":"Second"}]},
        {"question":"Multiple","isMultiSelect":true,"options":[{"id":"a","text":"A"},{"id":"b","text":"B"}]}
    ]}"""
    private val event = Json.decodeFromString<StreamEventPayload>(
        """{"type":"tool_call_start","toolId":"t","stepIndex":272,"askQuestion":$snapshot}"""
    )
    private val ask = requireNotNull(event.askQuestion)

    @Test
    fun historyAndStreamStayInSyncAcrossReplayAndRollback() {
        val tool = Json.decodeFromString<ToolCallItem>("""{"id":"t","askQuestion":$snapshot}""")
        assertEquals(ask, tool.askQuestion)
        val msg = AppState.applyStreamSnapshot(ChatMessage(), event, 10)
        assertEquals(ask, msg.timelineSegments.single().tool?.askQuestion)
        assertSame(msg, AppState.applyStreamSnapshot(msg, event, 20))
        val older = event.copy(stepIndex = 271, toolId = "old", askQuestion = ask.copy(stepIndex = 271))
        assertSame(msg, AppState.applyStreamSnapshot(msg, older, 30))
        val pending = ask.copy(status = "answered", submitting = true)
        val optimistic = AppState.withQuestion(msg, msg.toolCalls.single(), pending)
        assertSame(optimistic, AppState.applyStreamSnapshot(optimistic, event, 40))
        assertEquals(msg, AppState.withQuestion(optimistic, optimistic.toolCalls.single(), ask))
        val answered = pending.copy(submitting = false, answers = listOf(QuestionAnswer(listOf("x"))))
        val done = AppState.applyStreamSnapshot(optimistic, event.copy(type = "tool_call_result", askQuestion = answered), 50)
        assertEquals(answered, done.toolCalls.single().askQuestion)
        assertSame(done, AppState.applyStreamSnapshot(done, event, 60))
        val merged = AppState.mergeHistoryWithPendingLocals(listOf(msg), listOf(done), emptyMap()).first
        assertEquals(answered, merged.single().timelineSegments.single().tool?.askQuestion)
    }

    @Test
    fun missingStreamQuestionRecoversFromHistoryWithoutOverwritingDeltas() {
        val history = Json.decodeFromString<ChatMessage>(
            """{"toolCalls":[{"id":"t","askQuestion":$snapshot}]}"""
        )
        val recovered = requireNotNull(AppState.waitingQuestionEvent(listOf(history)))
        val local = ChatMessage(id = "local", content = "live", isStreaming = true, isThinkingActive = true)
        val updated = AppState.applyStreamSnapshot(local, recovered, 10)
        assertEquals("local", updated.id)
        assertEquals("live", updated.content)
        assertFalse(updated.isThinkingActive)
        assertEquals(ask, updated.timelineSegments.single().tool?.askQuestion)
        assertSame(updated, AppState.applyStreamSnapshot(updated, event, 20))
        assertSame(local, AppState.applyStreamSnapshot(local, event.copy(stepIndex = 42), 20))
        assertNull(AppState.waitingQuestionEvent(listOf(history, ChatMessage(role = ChatRole.USER))))
    }

    @Test
    fun validateSingleMultipleOtherAndSkip() {
        val single = QuestionAnswer().toggle("x", false).toggle("y", false)
        assertEquals(listOf("y"), single.selectedOptionIds)
        val multiple = QuestionAnswer().toggle("b", true).toggle("a", true)
        assertEquals(listOf("b", "a"), multiple.selectedOptionIds)
        assertEquals(listOf("a"), multiple.toggle("b", true).selectedOptionIds)
        assertThrows(IllegalArgumentException::class.java) { ask.submission(listOf(single.copy(writeInResponse = "x"), multiple), false) }
        assertThrows(IllegalArgumentException::class.java) { ask.submission(List(2) { QuestionAnswer() }, false) }
        assertTrue(ask.submission(emptyList(), true).cancelled)
        assertTrue(ask.submission(listOf(single, QuestionAnswer()), false).answers.last().skipped)
    }

    @Test
    fun postAndCheckReceipt() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok":true,"stepIndex":272}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true,"stepIndex":271}"""))
            val body = ask.submission(listOf(QuestionAnswer(writeInResponse = " custom "), QuestionAnswer(listOf("a","b"))), false)
            val api = ConversationServiceClient()
            fun submit() = runBlocking {
                api.submitQuestionAnswers(server.url("/").toString(), null, "conversation", body)
            }
            submit()
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/conversations/conversation/question", request.path)
            assertEquals("custom", body.answers.first().writeInResponse)
            assertEquals(body, Json.decodeFromString<QuestionSubmission>(request.body.readUtf8()))
            assertThrows(Exception::class.java) { submit() }
        }
    }
}
