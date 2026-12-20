package com.mobileclaude.app.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.*
import org.commonmark.node.Text as MdText
import org.commonmark.parser.Parser
import java.net.URI

private val parser by lazy {
    Parser.builder().extensions(listOf(TablesExtension.create(), StrikethroughExtension.create())).build()
}

internal fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }

// Limit both composition depth and the number of views for pathological messages.
internal fun parseReply(source: String): Node? = try {
    val root = parser.parse(source)
    var nodes = 0
    fun withinLimits(node: Node, depth: Int): Boolean =
        depth <= 24 && ++nodes <= 4096 && node.children().all { withinLimits(it, depth + 1) }
    root.takeIf { withinLimits(root, 0) }
} catch (_: RuntimeException) {
    null
} catch (_: StackOverflowError) {
    null
}

private fun webUrl(destination: String): Boolean = runCatching {
    val uri = URI(destination)
    (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
        !uri.host.isNullOrBlank() && uri.userInfo == null
}.getOrDefault(false)

internal fun inlineReply(node: Node, codeStyle: SpanStyle, linkStyle: SpanStyle,
                         listener: LinkInteractionListener): AnnotatedString = buildAnnotatedString {
    fun visit(parent: Node) {
        for (child in parent.children()) {
            when (child) {
                is MdText -> append(child.literal)
                is SoftLineBreak, is HardLineBreak -> append('\n')
                is HtmlInline -> append(child.literal)
                is Code -> withStyle(codeStyle) { append(child.literal) }
                is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { visit(child) }
                is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { visit(child) }
                is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { visit(child) }
                is Link -> if (webUrl(child.destination) && child.firstChild != null) {
                    withLink(LinkAnnotation.Url(child.destination, TextLinkStyles(style = linkStyle), listener)) {
                        visit(child)
                    }
                } else visit(child)
                // Show alternative text without fetching any remote images.
                is Image -> { append("［图片"); if (child.firstChild != null) { append(" · "); visit(child) }; append("］") }
                else -> visit(child)
            }
        }
    }
    visit(node)
}

@Composable
internal fun ReplyMarkdown(source: String) {
    // Keep the previous formatted prefix visible while the next streaming chunk parses.
    val result by produceState<Pair<String, Node?>?>(null, source) {
        value = source to withContext(Dispatchers.Default) { parseReply(source) }
    }
    val current = result?.takeIf { source.startsWith(it.first) }
    val root = current?.second
    SelectionContainer {
        if (root == null) {
            Text(source, fontSize = 16.sp, lineHeight = 26.sp)
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (block in root.children()) ReplyBlock(block)
            }
        }
    }
}

@Composable
private fun InlineText(node: Node, size: Int = 16, bold: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    val text = remember(node, colors, handler, context) {
        val code = SpanStyle(fontFamily = FontFamily.Monospace, background = colors.onSurface.copy(alpha = .08f))
        val link = SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline)
        inlineReply(node, code, link) { annotation ->
            runCatching { handler.openUri((annotation as LinkAnnotation.Url).url) }
                .onFailure { Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show() }
        }
    }
    Text(text, fontSize = size.sp, lineHeight = (size + 10).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}

@Composable
private fun ReplyBlock(block: Node) {
    when (block) {
        is Heading -> InlineText(block, when (block.level) { 1 -> 22; 2 -> 20; 3 -> 18; else -> 16 }, true)
        is ThematicBreak -> HorizontalDivider()
        is HtmlBlock -> Text(block.literal, fontSize = 16.sp, lineHeight = 26.sp)
        is FencedCodeBlock -> ReplyCode(block.literal, block.info.orEmpty().substringBefore(' ').take(24))
        is IndentedCodeBlock -> ReplyCode(block.literal, "")
        is ListBlock -> {
            val start = (block as? OrderedList)?.markerStartNumber
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for ((index, item) in block.children().withIndex()) {
                    Row {
                        Text(if (start == null) "•" else "${start + index}.",
                            color = MaterialTheme.colorScheme.primary, fontSize = 16.sp, lineHeight = 26.sp,
                            modifier = Modifier.padding(end = 7.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (child in item.children()) ReplyBlock(child)
                        }
                    }
                }
            }
        }
        is BlockQuote -> {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Spacer(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (child in block.children()) ReplyBlock(child)
                }
            }
        }
        is TableBlock -> ReplyTable(block)
        else -> InlineText(block)
    }
}

@Composable
private fun ReplyCode(literal: String, language: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(12.dp), color = colors.surfaceContainer) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(language.ifBlank { "代码" }, Modifier.weight(1f), fontSize = 12.sp,
                    color = colors.onSurfaceVariant)
                TextButton(onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("代码", literal)))
                    }
                }) { Text("复制", fontSize = 13.sp) }
            }
            Text(literal.removeSuffix("\n"), fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                lineHeight = 20.sp, softWrap = false,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
        }
    }
}

@Composable
private fun ReplyTable(table: TableBlock) {
    val colors = MaterialTheme.colorScheme
    val rows = remember(table) {
        table.children().flatMap { it.children() }.map { it.children().toList() }.toList()
    }
    val widths = remember(rows) {
        rows.firstOrNull().orEmpty().indices.map { i ->
            val chars = rows.maxOf { row -> row.getOrNull(i)?.children()?.sumOf {
                (it as? MdText)?.literal?.length ?: 6
            } ?: 0 }
            (chars * 13 + 24).coerceIn(84, 230).dp
        }
    }
    Surface(shape = RoundedCornerShape(10.dp), color = colors.surfaceContainerLow) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            for ((index, row) in rows.withIndex()) {
                if (index > 0) HorizontalDivider(Modifier.width(widths.fold(0.dp) { a,b -> a+b }))
                Row(if (index == 0) Modifier.background(colors.surfaceContainerHigh) else Modifier) {
                    for ((i, cell) in row.withIndex()) {
                        Box(Modifier.width(widths.getOrElse(i) { 100.dp }).padding(8.dp)) {
                            InlineText(cell, 14, index == 0)
                        }
                    }
                }
            }
        }
    }
}
