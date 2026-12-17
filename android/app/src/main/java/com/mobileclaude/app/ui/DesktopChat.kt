package com.mobileclaude.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobileclaude.app.network.*
import java.util.UUID
import kotlinx.coroutines.*

internal fun withLiveMessages(history: List<DesktopMessage>, turn: DesktopTurn?): List<DesktopMessage> {
    if (turn == null || turn.status == "idle") return history
    val prompt = DesktopMessage("user",turn.prompt)
    val answer = DesktopMessage("assistant",turn.text)
    val sent = history.lastIndexOf(prompt)
    if (sent >= 0 && history.getOrNull(sent+1) == answer) return history
    if (turn.status == "completed" && sent >= 0 && sent < history.lastIndex) return history
    return buildList {
        addAll(history)
        if (history.lastOrNull() != prompt) add(prompt)
        if (turn.text.isNotBlank()) add(answer)
    }
}

internal data class MobileRequest(val action: String, val key: String, val text: String? = null)

@Composable
internal fun DesktopComposer(
    pair: DesktopPair,
    thread: DesktopThread,
    history: List<DesktopMessage>,
    list: LazyListState,
    turn: DesktopTurn?,
    show: (DesktopTurn?) -> Unit,
    onCompleted: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    var input by rememberSaveable(thread.id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var request by remember(thread.id) { mutableStateOf<MobileRequest?>(null) }
    var retry by remember(thread.id) { mutableStateOf<MobileRequest?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(true) }
    var generation by remember { mutableIntStateOf(0) }
    val latestTurn by rememberUpdatedState(turn)
    val latestHistory by rememberUpdatedState(history)
    val latestRefresh by rememberUpdatedState(onCompleted)

    fun submit(next: MobileRequest?) {
        submitting = true
        failure = null
        request = next
        generation++
    }
    LaunchedEffect(thread.id,generation) {
        val submitted = request
        var action = submitted
        var wasActive = latestTurn?.active == true
        var failures = 0
        var pending = true
        while (isActive) {
            try {
                val op = action
                val state = withContext(Dispatchers.IO) {
                    pair.turn(thread,op?.action ?: "status",op?.key,op?.text)
                }
                action = null
                submitting = false
                failure = null
                failures = 0
                if (pending && op?.action == "send") {
                    if (input.text == op.text) input = TextFieldValue()
                    retry = null
                    list.scrollToItem(0)
                }
                pending = false
                val bottom = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 24
                show(state)
                if (bottom && state.active) list.scrollToItem(0)
                if (!state.active) {
                    if (state.status != "idle" && (wasActive || submitted != null)) {
                        if (state.status == "failed" && input.text.isBlank() &&
                            latestHistory.lastOrNull()?.text != state.prompt) {
                            input = TextFieldValue(state.prompt)
                        }
                        latestRefresh()
                    }
                    break
                }
                wasActive = true
                delay(500)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is DesktopRejected || e is javax.net.ssl.SSLException || e.message?.startsWith("配对已过期") == true) {
                    failure = if (e is javax.net.ssl.SSLException) "请重新扫码连接电脑" else e.message
                    retry = null
                    submitting = false
                    break
                }
                failures++
                if (failures >= 3 && action != null) {
                    failure = if (action?.action == "send") "尚未确认送达，重试会沿用同一消息编号。" else "与电脑的连接中断。"
                    retry = action
                    submitting = false
                    break
                }
                failure = "连接中断，正在重连…"
                if (action == null) submitting = false
                delay(900L*failures.coerceAtMost(10))
            }
        }
    }

    val active = turn?.active == true
    Surface(color = colors.background,modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom=8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min=36.dp),verticalAlignment = Alignment.CenterVertically) {
                if (active || submitting) {
                    CircularProgressIndicator(Modifier.size(14.dp),strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                val label = failure ?: when {
                    submitting && request?.action == "send" -> "正在发送…"
                    submitting && request?.action == "stop" -> "正在停止…"
                    submitting -> "正在同步电脑…"
                    turn?.status == "idle" || turn == null -> "电脑端 Codex · 原会话"
                    else -> turn.detail
                }
                Text(label,Modifier.weight(1f),fontSize = 12.sp,lineHeight = 17.sp,
                    color = if (failure != null || turn?.status == "failed") colors.error else colors.onSurfaceVariant)
                if (!submitting && failure != null) {
                    TextButton({ submit(retry) }) { Text("重试") }
                } else if (active) {
                    TextButton({ submit(MobileRequest("stop",turn.key)) },enabled = !submitting) {
                        Text("停止",color = colors.error)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(input, {
                    if (it.text.length <= 16000) input = it
                }, modifier = Modifier.weight(1f).heightIn(max=128.dp),
                    enabled = !submitting && retry == null, maxLines = 5,
                    placeholder = { Text("给电脑上的 Codex 发消息",fontSize = 14.sp) },
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = colors.outline, focusedContainerColor = colors.surface,
                        unfocusedContainerColor = colors.surface))
                FilledIconButton(onClick = {
                    keyboard?.hide()
                    submit(MobileRequest("send",UUID.randomUUID().toString(),input.text))
                }, enabled = input.text.isNotBlank() && input.composition == null && !active && !submitting &&
                        retry == null && failure == null, shape = CircleShape,
                    modifier = Modifier.size(46.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Send,"发送到电脑上的原对话")
                }
            }
        }
    }
}
