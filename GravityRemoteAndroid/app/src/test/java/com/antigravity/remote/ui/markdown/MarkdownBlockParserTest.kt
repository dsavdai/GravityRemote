package com.antigravity.remote.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownBlockParserTest {
    @Test
    fun parsesHeadingsCodeBlocksTablesAlertsAndLists() {
        val md = """
            # 一级标题

            普通段落文字。

            ```kotlin
            val x = 42
            ```

            | 名称 | 数量 | 对齐 |
            | :--- | :---: | ---: |
            | Alpha | 10 | 99% |

            > [!WARNING]
            > 注意操作风险

            - [x] 已完成任务
            - [ ] 待办任务

            ${'$'}${'$'}
            E = mc^2
            ${'$'}${'$'}
        """.trimIndent()

        val blocks = MarkdownBlockParser.parse(md)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertEquals(1, (blocks[0] as MarkdownBlock.Heading).level)

        assertTrue(blocks[1] is MarkdownBlock.Paragraph)

        val code = blocks[2] as MarkdownBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("val x = 42", code.code)
        assertTrue(code.isClosed)

        val table = blocks[3] as MarkdownBlock.Table
        assertEquals(listOf("名称", "数量", "对齐"), table.headers)
        assertEquals(
            listOf(
                MarkdownColumnAlignment.LEADING,
                MarkdownColumnAlignment.CENTER,
                MarkdownColumnAlignment.TRAILING
            ),
            table.alignments
        )
        assertEquals("Alpha", table.rows[0][0])

        val quote = blocks[4] as MarkdownBlock.Blockquote
        assertEquals(MarkdownAlertKind.WARNING, quote.alert)
        assertEquals(listOf("注意操作风险"), quote.lines)

        val list = blocks[5] as MarkdownBlock.BulletList
        assertEquals(true, list.items[0].taskChecked)
        assertEquals(false, list.items[1].taskChecked)

        val math = blocks[6] as MarkdownBlock.MathBlock
        assertEquals("E = mc^2", math.expression)
    }

    @Test
    fun handlesUnclosedStreamingCodeFence() {
        val md = "```python\nprint('hello')"
        val blocks = MarkdownBlockParser.parse(md)
        assertEquals(1, blocks.size)
        val code = blocks[0] as MarkdownBlock.CodeBlock
        assertEquals("python", code.language)
        assertFalse(code.isClosed)
        assertEquals("print('hello')", code.code)
    }

    @Test
    fun splitsIndentedCodeFenceInsideListAndHandlesEscapedTablePipes() {
        val md = """
            - 第一步配置：
              ```bash
              echo "ok"
              ```
            - 第二步验证

            | 表达式 | 说明 |
            | --- | --- |
            | foo\\| bar | 偶数反斜杠应正常分列 |
            | a\|b | 奇数反斜杠应保留字面竖线 |
        """.trimIndent()

        val blocks = MarkdownBlockParser.parse(md)
        assertTrue(blocks.any { it is MarkdownBlock.CodeBlock && it.language == "bash" && it.code == "echo \"ok\"" })
        val table = blocks.filterIsInstance<MarkdownBlock.Table>().single()
        assertEquals(listOf("foo\\\\", "bar"), table.rows[0].take(2))
        assertEquals(listOf("a|b", "奇数反斜杠应保留字面竖线"), table.rows[1])
    }
}
