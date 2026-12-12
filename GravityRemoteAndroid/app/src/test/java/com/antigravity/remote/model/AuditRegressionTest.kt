package com.antigravity.remote.model

import com.antigravity.remote.service.ConversationServiceClient
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.components.ImageDecodeCache
import com.antigravity.remote.ui.markdown.SyntaxHighlighter
import kotlinx.serialization.json.Json
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class AuditRegressionTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun sanitizeAuthTokenStripsNonAsciiAndControlCharsWithoutThrowingInOkHttp() {
        assertTrue(ConversationServiceClient.hasInvalidTokenChars("abc中文123"))
        assertTrue(ConversationServiceClient.hasInvalidTokenChars("tok\nen"))
        assertTrue(ConversationServiceClient.hasInvalidTokenChars("tok en"))
        assertFalse(ConversationServiceClient.hasInvalidTokenChars("demoToken_1234567890abcdefXYZ"))

        val dirty = "  tok\r\n中文_123\u0007!  "
        val cleaned = ConversationServiceClient.sanitizeAuthToken(dirty)
        assertEquals("tok_123!", cleaned)

        val builder = Request.Builder().url("http://127.0.0.1:8765/health")
        ConversationServiceClient.applyAuthHeaders(builder, dirty)
        val req = builder.build()
        assertEquals("tok_123!", req.header("x-antigravity-csrf-token"))
        assertEquals("Bearer tok_123!", req.header("Authorization"))
    }

    @Test
    fun mergeHistoryDoesNotDropRepeatedIdenticalUserPhrases() {
        val existingRemote = listOf(
            ChatMessage(id = "r1", role = ChatRole.USER, content = "继续"),
            ChatMessage(id = "r2", role = ChatRole.ASSISTANT, content = "好的")
        )
        val pending1 = ChatMessage(
            id = "local-1",
            role = ChatRole.USER,
            content = "继续",
            deliveryStatus = MessageDeliveryStatus.QUEUED,
            clientMessageId = "cmid-1"
        )
        val pending2 = ChatMessage(
            id = "local-2",
            role = ChatRole.USER,
            content = "继续",
            deliveryStatus = MessageDeliveryStatus.SENDING,
            clientMessageId = "cmid-2"
        )
        val failed = ChatMessage(
            id = "local-failed",
            role = ChatRole.USER,
            content = "继续",
            deliveryStatus = MessageDeliveryStatus.FAILED
        )

        val baselines = mapOf("local-1" to 1, "local-2" to 1)

        // 1. 远端尚未落库新消息时，两条相同短语“继续”都必须保留，不可因历史末尾是“继续”而误删
        val (mergedBefore, consumedBefore) = AppState.mergeHistoryWithPendingLocals(
            remoteMessages = existingRemote,
            localMessages = existingRemote + listOf(pending1, pending2, failed),
            remoteUserBaselines = baselines
        )
        assertTrue(consumedBefore.isEmpty())
        assertEquals(5, mergedBefore.size)
        assertTrue(mergedBefore.any { it.id == "local-1" })
        assertTrue(mergedBefore.any { it.id == "local-2" })
        assertTrue(mergedBefore.any { it.id == "local-failed" })

        // 2. 远端落库第 1 条（不带 cmid，仅靠基线后新增计数消费配额）时，只消掉第 1 条，第 2 条仍保留
        val remoteAfterOne = existingRemote + ChatMessage(id = "r3", role = ChatRole.USER, content = "继续")
        val (mergedAfterOne, consumedOne) = AppState.mergeHistoryWithPendingLocals(
            remoteMessages = remoteAfterOne,
            localMessages = existingRemote + listOf(pending1, pending2, failed),
            remoteUserBaselines = baselines
        )
        assertEquals(setOf("local-1"), consumedOne)
        assertFalse(mergedAfterOne.any { it.id == "local-1" })
        assertTrue(mergedAfterOne.any { it.id == "local-2" })
        assertTrue(mergedAfterOne.any { it.id == "local-failed" })

        // 3. 远端通过 clientMessageId 精确确认第 2 条后两条都移除，FAILED 保留
        val remoteAfterTwo = remoteAfterOne + ChatMessage(
            id = "r4",
            role = ChatRole.USER,
            content = "继续",
            clientMessageId = "cmid-2"
        )
        val (mergedAfterTwo, consumedTwo) = AppState.mergeHistoryWithPendingLocals(
            remoteMessages = remoteAfterTwo,
            localMessages = existingRemote + listOf(pending1, pending2, failed),
            remoteUserBaselines = baselines
        )
        assertEquals(setOf("local-1", "local-2"), consumedTwo)
        assertFalse(mergedAfterTwo.any { it.id == "local-1" })
        assertFalse(mergedAfterTwo.any { it.id == "local-2" })
        assertTrue(mergedAfterTwo.any { it.id == "local-failed" })
    }

    @Test
    fun customEnumSerializersTolerateJsonNullAndProjectDisplayNameMasksUuid() {
        val raw = """
            {
              "id": "conv-1",
              "metadata": {"projectId": "18e8ae72-26aa-4401-9261-79cf01c1077f"},
              "state": {"runState": null}
            }
        """.trimIndent()
        val conv = json.decodeFromString<RemoteConversation>(raw)
        assertEquals("项目工作区", conv.projectDisplayName)
        assertEquals(ConversationRunState.IDLE, conv.runState)

        val msgRaw = """
            {
              "id": "m1",
              "role": null,
              "deliveryStatus": null,
              "toolCalls": [{"id": "t1", "status": null}],
              "approvals": [{"id": "a1", "decision": null}]
            }
        """.trimIndent()
        val msg = json.decodeFromString<ChatMessage>(msgRaw)
        assertEquals(ChatRole.ASSISTANT, msg.role)
        assertEquals(ToolExecutionStatus.COMPLETED, msg.toolCalls.first().status)
    }

    @Test
    fun planChecklistItemListKeyDisambiguatesDuplicateTitles() {
        val a = PlanChecklistItem(title = "验证构建", status = "pending")
        val b = PlanChecklistItem(title = "验证构建", status = "pending")
        assertNotEquals(a.listKey(0), b.listKey(1))
    }

    @Test
    fun axisLabelPreservesNegativeSign() {
        assertEquals("-5万", TokenNumberFormatter.axisLabel(-50_000L))
        assertEquals("-2000万", TokenNumberFormatter.axisLabel(-20_000_000L))
        assertEquals("-1.5亿", TokenNumberFormatter.axisLabel(-150_000_000L))
        assertEquals("-850", TokenNumberFormatter.axisLabel(-850L))
    }

    @Test
    fun preferencesFromRawIgnoresCase() {
        assertEquals(SurfaceMaterialPreference.FROSTED_TRANSLUCENT, SurfaceMaterialPreference.fromRaw("CLEAR"))
        assertEquals(AppAppearanceMode.DARK, AppAppearanceMode.fromRaw("Dark "))
        assertEquals(ToolPermissionPreset.STRICT, ToolPermissionPreset.fromRaw("STRICT"))
        assertEquals(AntigravityModel.CLAUDE_OPUS_55, AntigravityModel.fromRaw("CLAUDE-OPUS-5-5"))
        assertEquals(WeeklyQuotaPlan.ULTRA_PLUS, WeeklyQuotaPlan.fromRaw("ultraplus"))
    }

    @Test
    fun imageDownsampleAndExifOrientationParsingWorkSafely() {
        assertEquals(1, ImageDecodeCache.calculateInSampleSize(800, 600, 1080))
        assertEquals(2, ImageDecodeCache.calculateInSampleSize(4000, 3000, 1080))
        assertEquals(8, ImageDecodeCache.calculateInSampleSize(4000, 3000, 256))

        // 构造合法 JPEG + APP1 EXIF (Little Endian II, Orientation = 6)
        val jpegLe = buildJpegWithExifOrientation(orientation = 6, littleEndian = true)
        assertEquals(6, ImageDecodeCache.parseJpegExifOrientation(jpegLe))

        // 构造合法 JPEG + APP1 EXIF (Big Endian MM, Orientation = 8)
        val jpegBe = buildJpegWithExifOrientation(orientation = 8, littleEndian = false)
        assertEquals(8, ImageDecodeCache.parseJpegExifOrientation(jpegBe))

        // 损坏/非 JPEG 字节安全回退 1
        assertEquals(1, ImageDecodeCache.parseJpegExifOrientation(byteArrayOf(0x01, 0x02, 0x03)))
    }

    @Test
    fun syntaxHighlighterCacheDoesNotCollideOnHashCollisions() {
        // Java/Kotlin String.hashCode() 经典碰撞对："Aa" 与 "BB"
        val code1 = "val x = \"Aa\""
        val code2 = "val x = \"BB\""
        assertEquals(code1.hashCode(), code2.hashCode())
        val h1 = SyntaxHighlighter.highlight(code1, "kotlin", isDark = true)
        val h2 = SyntaxHighlighter.highlight(code2, "kotlin", isDark = true)
        assertEquals(code1, h1.text)
        assertEquals(code2, h2.text)
    }

    private fun buildJpegWithExifOrientation(orientation: Int, littleEndian: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        // SOI
        out.write(0xFF)
        out.write(0xD8)
        // APP1 marker
        out.write(0xFF)
        out.write(0xE1)

        val tiff = ByteArrayOutputStream()
        if (littleEndian) {
            tiff.write('I'.code)
            tiff.write('I'.code)
            tiff.write(0x2A)
            tiff.write(0x00)
            // IFD0 offset = 8
            tiff.write(0x08); tiff.write(0x00); tiff.write(0x00); tiff.write(0x00)
            // 1 entry
            tiff.write(0x01); tiff.write(0x00)
            // Tag 0x0112 (Orientation), type SHORT (3), count 1, value = orientation
            tiff.write(0x12); tiff.write(0x01)
            tiff.write(0x03); tiff.write(0x00)
            tiff.write(0x01); tiff.write(0x00); tiff.write(0x00); tiff.write(0x00)
            tiff.write(orientation and 0xFF); tiff.write((orientation ushr 8) and 0xFF)
            tiff.write(0x00); tiff.write(0x00)
        } else {
            tiff.write('M'.code)
            tiff.write('M'.code)
            tiff.write(0x00)
            tiff.write(0x2A)
            // IFD0 offset = 8
            tiff.write(0x00); tiff.write(0x00); tiff.write(0x00); tiff.write(0x08)
            // 1 entry
            tiff.write(0x00); tiff.write(0x01)
            // Tag 0x0112, type SHORT (3), count 1, value = orientation
            tiff.write(0x01); tiff.write(0x12)
            tiff.write(0x00); tiff.write(0x03)
            tiff.write(0x00); tiff.write(0x00); tiff.write(0x00); tiff.write(0x01)
            tiff.write((orientation ushr 8) and 0xFF); tiff.write(orientation and 0xFF)
            tiff.write(0x00); tiff.write(0x00)
        }
        val tiffBytes = tiff.toByteArray()
        val segLen = 2 + 6 + tiffBytes.size
        out.write((segLen ushr 8) and 0xFF)
        out.write(segLen and 0xFF)
        out.write(byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0))
        out.write(tiffBytes)
        // EOI
        out.write(0xFF)
        out.write(0xD9)
        return out.toByteArray()
    }
}
