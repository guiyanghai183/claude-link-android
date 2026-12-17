package com.mobileclaude.app.ui

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.*
import org.junit.Assert.*
import org.junit.Test

class ReplyMarkdownTest {
    private fun inline(source: String) = inlineReply(parseReply(source)!!.firstChild,
        SpanStyle(fontFamily = FontFamily.Monospace), SpanStyle()) { }

    @Test fun assistantFormattingAndInlineCode() {
        val result = inline("**结果** 和 `a*b`、~~旧值~~")
        assertEquals("结果 和 a*b、旧值", result.text)
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(result.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
        assertTrue(result.spanStyles.any { it.item.textDecoration == TextDecoration.LineThrough })
    }

    @Test fun markdownBlocksAndWideTable() {
        val blocks = parseReply("## 训练\n\n> **进展**\n\n3. 一\n4. 二\n\n- 要点\n\n|轮次|奖励|\n|---|---|\n|1|12|")!!
            .children().toList()
        assertEquals(2, (blocks[0] as Heading).level)
        assertTrue(blocks[1] is BlockQuote)
        assertEquals(3, (blocks[2] as OrderedList).markerStartNumber)
        assertTrue(blocks[3] is BulletList)
        assertEquals(2, (blocks[4] as TableBlock).children().flatMap { it.children() }.count())
    }

    @Test fun unfinishedStreamingCodeIsStillCode() {
        val source = "```python\nprint('**保留**')"
        for (text in listOf(source, source+"\n```")) {
            val code = parseReply(text)!!.firstChild as FencedCodeBlock
            assertEquals("python", code.info)
            assertEquals("print('**保留**')\n", code.literal)
        }
    }

    @Test fun safeLinksOnlyAndNoImageLoading() {
        val text = inline("[查看](https://example.org/run) [本地](file:///tmp/x) [脚本](javascript:foo) ![图](https://example.org/image)")
        assertEquals(1, text.getLinkAnnotations(0, text.length).size)
        assertEquals("查看 本地 脚本 ［图片 · 图］", text.text)
    }

    @Test fun extremeDepthFallsBackToPlainText() {
        assertNull(parseReply("> ".repeat(40) + "text"))
    }
}
