package com.antigravity.remote.model

import com.antigravity.remote.service.ConversationServiceClient
import com.antigravity.remote.ui.markdown.FileReferenceCodec
import com.antigravity.remote.ui.markdown.MarkdownBlock
import com.antigravity.remote.ui.markdown.MarkdownBlockParser
import com.antigravity.remote.ui.markdown.MarkdownTaskState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncAndProjectRegressionTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun toolExecutionStatusHandlesCamelSnakeAndUnknownValues() {
        val raw = """
            [
              {"id":"1","name":"run_command","summary":"cmd","status":"awaitingApproval"},
              {"id":"2","name":"run_command","summary":"cmd","status":"awaiting_approval"},
              {"id":"3","name":"edit_file","summary":"edit","status":"error"},
              {"id":"4","name":"read_file","summary":"read","status":"future_status_xyz"}
            ]
        """.trimIndent()
        val parsed = json.decodeFromString<List<ToolCallItem>>(raw)
        assertEquals(ToolExecutionStatus.AWAITING_APPROVAL, parsed[0].status)
        assertEquals(ToolExecutionStatus.AWAITING_APPROVAL, parsed[1].status)
        assertEquals(ToolExecutionStatus.FAILED, parsed[2].status)
        assertEquals(ToolExecutionStatus.COMPLETED, parsed[3].status)
        // 缺失时间戳稳定落回哨兵 0L，避免每轮轮询判定变化
        assertEquals(0L, parsed[0].startedAt)
    }

    @Test
    fun studioOverviewDecodesLarge64BitTokenTotalsWithoutOverflow() {
        val raw = """
            {
              "revision": 42,
              "totalTokens": 5820000000,
              "totalInput": 4900000000,
              "cacheReadTokens": 4500000000,
              "models": [
                {"id": "gemini-4-neon", "tokens": 3200000000, "input": 500000000, "cacheRead": 2500000000, "cacheWrite": 200000000}
              ],
              "workspaces": [
                {"id": "示例项目", "tokens": 2300000000, "sessions": 4, "projectId": "18e8ae72-26aa-4401-9261-79cf01c1077f"}
              ]
            }
        """.trimIndent()
        val overview = json.decodeFromString<StudioOverview>(raw)
        assertEquals(5_820_000_000L, overview.totalTokens)
        assertEquals(3_200_000_000L, overview.models.first().tokens)
        assertEquals(3_200_000_000L, overview.models.first().totalInputTokens)
        assertEquals("18e8ae72-26aa-4401-9261-79cf01c1077f", overview.workspaces.first().projectId)
    }

    @Test
    fun projectsResponseAndDesktopChatMessageDecodeCleanly() {
        val projRaw = """
            {
              "defaultProjectDir": "/Users/test/Documents",
              "lastSelectedProjectId": "b78489f7-2e71-4066-820f-abb3ba583dfb",
              "projects": [
                {
                  "id": "outside-of-project",
                  "name": "全局工作区",
                  "isGlobal": true,
                  "conversationCount": 10,
                  "activeConversationCount": 8,
                  "totalTokens": 120000000
                },
                {
                  "id": "b78489f7-2e71-4066-820f-abb3ba583dfb",
                  "name": "Anti Gravity Remote",
                  "isGlobal": false,
                  "folders": [
                    {"uri": "file:///Users/test/Anti%20Gravity%20Remote", "path": "/Users/test/Anti Gravity Remote", "displayPath": "~/Anti Gravity Remote", "exists": true, "isGitRepo": true, "gitBranch": "main"}
                  ],
                  "primaryPath": "/Users/test/Anti Gravity Remote",
                  "conversationCount": 9,
                  "runningConversationCount": 1,
                  "totalTokens": 161957798
                }
              ]
            }
        """.trimIndent()
        val projResp = json.decodeFromString<ProjectsResponse>(projRaw)
        assertEquals(2, projResp.projects.size)
        assertEquals("main", projResp.projects[1].primaryGitBranch)
        assertTrue(projResp.projects[1].hasValidFolder)

        val histRaw = """
            {
              "conversationId": "c1",
              "title": "自动生成的标题",
              "projectId": "b78489f7-2e71-4066-820f-abb3ba583dfb",
              "projectName": "Anti Gravity Remote",
              "messages": [
                {
                  "id": "m1",
                  "role": "assistant",
                  "content": "完成修改",
                  "workedDurationMs": 12500,
                  "planSteps": [
                    {"title": "步骤一", "status": "done"},
                    {"title": "步骤二", "status": "in_progress"}
                  ],
                  "timelineSegments": [
                    {"id": "s1", "kind": "thinking", "text": "推演中", "durationSeconds": 3.2},
                    {"id": "s2", "kind": "text", "text": "完成修改"}
                  ],
                  "turnDiff": {
                    "turnStartIndex": 2,
                    "turnEndIndex": 6,
                    "totalAdditions": 12,
                    "totalDeletions": 3,
                    "files": [{"uri": "file:///a.kt", "fileName": "a.kt", "additions": 12, "deletions": 3}]
                  }
                }
              ]
            }
        """.trimIndent()
        val hist = json.decodeFromString<BridgeHistoryResponse>(histRaw)
        assertEquals("自动生成的标题", hist.title)
        assertEquals("Anti Gravity Remote", hist.projectName)
        assertEquals(2, hist.messages.first().planSteps.size)
        assertEquals(2, hist.messages.first().timelineSegments.size)
        assertNotNull(hist.messages.first().turnDiff)
    }

    @Test
    fun chineseHeaderTokenIsPureAscii() {
        val encoded = ConversationServiceClient.encodeAsciiHeaderToken("中文项目")
        assertTrue(encoded.all { it.code < 128 })
        assertFalse(encoded.contains(" "))
        assertEquals("%E4%B8%AD%E6%96%87%E9%A1%B9%E7%9B%AE", encoded)
    }

    @Test
    fun fileReferenceCodecHandlesSpacesChineseAndLineRanges() {
        val ref = FileReferenceCodec.parseFileURI(
            "file:///Users/demo/Projects/GravityRemote/AppState.kt#L12-L48"
        )
        assertEquals("AppState.kt", ref.fileName)
        assertEquals(12, ref.startLine)
        assertEquals(48, ref.endLine)
    }

    @Test
    fun markdownParserHandlesThreeStateTasksImagesEmptyMathAndShortTable() {
        val md = """
            ${'$'}${'$'}${'$'}${'$'}

            后文不应被空公式吞噬。

            ![架构图](file:///Users/test/arch.png)

            | 列1 | 列2 |
            | - | :-: |
            | `a|b` | x\|y |

            - [x] 完成
            - [/] 进行中
            - [ ] 待办
        """.trimIndent()

        val blocks = MarkdownBlockParser.parse(md)
        assertTrue(blocks[0] is MarkdownBlock.Paragraph)
        assertEquals("后文不应被空公式吞噬。", (blocks[0] as MarkdownBlock.Paragraph).text)

        val img = blocks[1] as MarkdownBlock.Image
        assertEquals("架构图", img.alt)
        assertEquals("file:///Users/test/arch.png", img.url)

        val tbl = blocks[2] as MarkdownBlock.Table
        assertEquals(listOf("`a|b`", "x|y"), tbl.rows[0])

        val list = blocks[3] as MarkdownBlock.BulletList
        assertEquals(MarkdownTaskState.CHECKED, list.items[0].taskState)
        assertEquals(MarkdownTaskState.IN_PROGRESS, list.items[1].taskState)
        assertEquals(MarkdownTaskState.UNCHECKED, list.items[2].taskState)
    }

    @Test
    fun decodesFourActivityModesAndAttentionFields() {
        val convRaw = """
            {
              "id": "fb54dbe8-8324-47e5-822f-1f51eab32766",
              "annotations": {"title": "配置GitHub汉化插件"},
              "state": {
                "runState": "RUN_STATE_IDLE",
                "activityMode": "waiting",
                "needsDecision": true,
                "hasUnread": true,
                "attentionKind": "decision",
                "attentionLabel": "等待你的决策",
                "backgroundTaskCount": 0
              }
            }
        """.trimIndent()
        val conv = json.decodeFromString<RemoteConversation>(convRaw)
        assertEquals(ConversationActivityMode.WAITING, conv.resolvedActivityMode)
        assertTrue(conv.needsDecision)
        assertTrue(conv.hasUnread)
        assertTrue(conv.needsAttention)
        assertEquals(ConversationAttentionKind.DECISION, conv.resolvedAttentionKind)
        assertEquals("等待你的决策", conv.attentionLabel)

        val standbyRaw = """
            {
              "id": "standby-1",
              "annotations": {"title": "后台监听"},
              "state": {
                "runState": "RUN_STATE_IDLE",
                "activityMode": "standby",
                "backgroundTaskCount": 2
              }
            }
        """.trimIndent()
        val standby = json.decodeFromString<RemoteConversation>(standbyRaw)
        assertEquals(ConversationActivityMode.STANDBY, standby.resolvedActivityMode)
        assertTrue(standby.isStandby)
        assertEquals(2, standby.backgroundTaskCount)

        val refWithHash = FileReferenceCodec.parseFileURI(
            "file:///Users/test/C%23%20Project/file#1.kt#L5-L9"
        )
        assertEquals("file#1.kt", refWithHash.fileName)
        assertEquals(5, refWithHash.startLine)
        assertEquals(9, refWithHash.endLine)
    }
}
