package com.mobileclaude.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobileclaude.app.AppViewModel
import com.mobileclaude.app.network.*
import kotlinx.coroutines.*

internal fun refreshSize(old: List<DesktopMessage>, latest: List<DesktopMessage>): Int {
    if (old.isEmpty() || latest.isEmpty()) return 0
    // Use the overlap only to estimate how many rows to re-read, never to discard messages.
    val overlap = (minOf(old.size, latest.size) downTo 1).firstOrNull { n ->
        old.takeLast(n) == latest.take(n)
    } ?: 0
    return old.size + latest.size - overlap
}

internal fun refreshTranscript(old: List<DesktopMessage>, first: DesktopPage,
                               fetch: (Int) -> DesktopPage): DesktopPage {
    if (old.isEmpty()) return first
    // Rebuild the previously visible range from the server. Repeated prompts
    // ("继续") cannot reliably identify a page boundary.
    val pages = ArrayDeque<List<DesktopMessage>>()
    pages.addFirst(first.messages)
    var count = first.messages.size
    var cursor = first.next
    val target = refreshSize(old, first.messages)
    while (cursor != null && count < target) {
        val offset = cursor
        val page = fetch(offset)
        pages.addFirst(page.messages)
        count += page.messages.size
        cursor = page.next?.takeIf { it > offset }
    }
    return DesktopPage(pages.flatten(), cursor)
}

@Composable
internal fun ColumnScope.ServerTranscript(vm: AppViewModel, window: String) {
    var rows by remember(window) { mutableStateOf(emptyList<DesktopMessage>()) }
    var before by remember(window) { mutableStateOf("") }
    var request by remember(window) { mutableStateOf("" to 0) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(window, request) {
        busy = true
        failed = false
        val cursor = request.first
        try {
            val (page, more) = vm.transcript(window, cursor)
            var next = more
            var loaded = page
            if (cursor.isBlank()) {
                val target = refreshSize(rows, page)
                while (next.isNotBlank() && loaded.size < target) {
                    val (older, token) = vm.transcript(window, next)
                    check(token != next && older.isNotEmpty())
                    loaded = older + loaded
                    next = token
                }
            }
            rows = if (cursor.isBlank()) loaded else loaded + rows
            before = next
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally { busy = false }
    }
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp)) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed) Text("读取失败，请重试。首次更新后请重新连接 SSH 同步服务。", color = MaterialTheme.colorScheme.error)
        if (!busy && !failed && rows.isEmpty()) {
            Text("当前窗口还没有可读取的问答。发送消息后刷新，或在实时终端查看进度。",
                Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Transcript(rows, list, "Codex", busy, before.isNotEmpty(),
            older = { request = before to request.second + 1 },
            refresh = { request = "" to request.second + 1 })
    }
}

@Composable
internal fun ColumnScope.Transcript(rows: List<DesktopMessage>, list: LazyListState,
    assistant: String, busy: Boolean, more: Boolean, older: () -> Unit, refresh: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val questions = remember(rows) { rows.indices.filter { rows[it].role == "user" } }
    var directory by remember { mutableStateOf(false) }
    fun jump(index: Int) {
        scope.launch {
            val target = rows.lastIndex - index
            list.scrollToItem(target)
            val layout = list.layoutInfo
            val height = layout.visibleItemsInfo.firstOrNull { it.index == target }?.size ?: return@launch
            list.scrollToItem(target, height - layout.viewportSize.height + layout.beforeContentPadding + layout.afterContentPadding)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ directory = true }, enabled = questions.isNotEmpty() || more) {
            Text("提问目录 · ${questions.size}${if (more) "+" else ""}")
        }
        Spacer(Modifier.weight(1f))
        if (refresh != null) TextButton(refresh, enabled = !busy) { Text("刷新") }
        TextButton({ scope.launch { list.scrollToItem(0) } }, enabled = rows.isNotEmpty()) { Text("最新") }
    }
    if (directory) AlertDialog(
        onDismissRequest = { directory = false },
        title = { Text("本次对话") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(questions.asReversed()) { index ->
                    TextButton({ directory = false; jump(index) }, Modifier.fillMaxWidth()) {
                        Text(rows[index].text.trim().take(240), Modifier.fillMaxWidth(),
                            color = colors.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            fontSize = 15.sp, lineHeight = 22.sp)
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
                if (more) item { TextButton(older, enabled = !busy) { Text(if (busy) "加载中…" else "加载更早的提问") } }
            }
        },
        confirmButton = { TextButton({ directory = false }) { Text("关闭") } })
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true,
        contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        itemsIndexed(rows.asReversed()) { _, message ->
            if (message.role == "user") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Surface(shape = RoundedCornerShape(18.dp,18.dp,4.dp,18.dp), color = colors.primaryContainer,
                        modifier = Modifier.widthIn(max = 540.dp).fillMaxWidth(.91f)) {
                        Column(Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) {
                            Text("你", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            ReadingText(message.text, font = 16)
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp)) {
                    var selecting by remember(message.text) { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(assistant, Modifier.weight(1f), fontSize = 15.sp,
                            color = colors.primary, fontWeight = FontWeight.SemiBold)
                        TextButton({ selecting = !selecting }) { Text(if (selecting) "返回排版" else "选译") }
                    }
                    if (selecting) ReadingText(message.text, font = 16) else ReplyMarkdown(message.text)
                }
            }
        }
        if (more) item { TextButton(older, Modifier.fillMaxWidth(), enabled = !busy) {
            Text(if (busy) "加载中…" else "加载更早消息")
        } }
    }
}
