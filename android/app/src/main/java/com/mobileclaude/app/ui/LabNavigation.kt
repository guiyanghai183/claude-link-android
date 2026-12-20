package com.mobileclaude.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobileclaude.app.AppViewModel
import com.mobileclaude.app.data.*

private val pages = listOf(MainTab.CODEX to "Codex", MainTab.GPU to "算力",
    MainTab.CURVES to "曲线", MainTab.FILES to "结果", MainTab.SERVERS to "服务器")

@Composable
internal fun LabIcon(tab: MainTab, ink: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        val pen = Stroke(1.8f*u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun pt(x: Int, y: Int) = Offset(x*u, y*u)
        fun box(x: Int, y: Int, w: Int, h: Int, r: Float = 3f) =
            drawRoundRect(ink, pt(x,y), Size(w*u,h*u), CornerRadius(r*u), style = pen)
        fun line(x: Int,y: Int,xx: Int,yy: Int) = drawLine(ink,pt(x,y),pt(xx,yy),pen.width,StrokeCap.Round)
        when (tab) {
            MainTab.CODEX, MainTab.CHATS -> {
                box(2,4,20,16,4f)
                line(6,9,9,12); line(9,12,6,15); line(12,15,17,15)
            }
            MainTab.GPU -> {
                box(5,5,14,14); box(9,9,6,6,1.4f)
                for (i in 8..16 step 4) {
                    line(i,2,i,5); line(i,19,i,22); line(2,i,5,i); line(19,i,22,i)
                }
            }
            MainTab.CURVES -> {
                line(3,4,3,20); line(3,20,21,20)
                line(6,15,11,10); line(11,10,14,13); line(14,13,21,5)
                drawCircle(ink,1.7f*u,pt(21,5))
            }
            MainTab.FILES -> {
                box(2,7,20,14); line(5,4,19,4)
                drawPath(Path().apply {
                    moveTo(10*u,10*u); lineTo(16*u,14*u); lineTo(10*u,18*u); close()
                },ink)
            }
            MainTab.SERVERS -> for (y in listOf(3,14)) {
                box(2,y,20,7,2.4f); drawCircle(ink,1.15f*u,Offset(6*u,(y+3.5f)*u))
                line(14,y+4,18,y+4)
            }
        }
    }
}

@Composable
internal fun LabTabs(current: MainTab, select: (MainTab) -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(color = c.surface.copy(alpha = .97f)) {
        Column {
            HorizontalDivider(thickness = .5.dp, color = c.outline.copy(alpha = .55f))
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 6.dp, vertical = 5.dp)) {
                pages.forEach { (tab,label) ->
                    val active = tab == current
                    val ink = if (active) c.primary else c.onSurfaceVariant
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(19.dp))
                        .background(if (active) ink.copy(alpha = .095f) else Color.Transparent)
                        .semantics { selected = active }
                        .clickable(role = Role.Tab) { select(tab) }.padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        LabIcon(tab, ink, Modifier.size(24.dp))
                        Text(label, color = ink, fontSize = 11.sp, lineHeight = 16.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SearchBarField(value: String, placeholder: String, change: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(c.surfaceVariant, RoundedCornerShape(13.dp))
        .padding(horizontal = 10.dp).heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Search, null, tint = c.onSurfaceVariant, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.onSurfaceVariant, maxLines = 1)
            BasicTextField(value, change, Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
                singleLine = true, cursorBrush = SolidColor(c.primary))
        }
        if (value.isNotEmpty()) IconButton({ change("") }, Modifier.size(36.dp)) {
            Icon(Icons.Default.Close,"清除搜索", tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistorySheet(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf<CliSession?>(null) }
    val windows = vm.codexWindows
    val matches = remember(vm.cliSessions, query) {
        vm.cliSessions.filter { session ->
            listOf(session.title,session.projectPath,session.id,session.preview).any { it.contains(query.trim(),true) }
        }.groupBy { if (it.running || it.windowId != null) "已打开或运行中" else "最近对话" }
    }
    ModalBottomSheet(onDismissRequest = vm::dismissCliSessionPicker,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.background) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.92f).imePadding().padding(horizontal = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("历史对话", fontWeight = FontWeight.Bold, fontSize = 25.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = vm::dismissCliSessionPicker) { Text("完成") }
            }
            DesktopEntry { vm.dismissCliSessionPicker(); vm.desktopVisible = true }
            Spacer(Modifier.height(10.dp))
            SearchBarField(query, "搜索服务器对话、目录或会话编号") { query = it }
            if (windows.size >= 6) Text("窗口已满，关闭一个窗口后可恢复其他对话。", color = c.onSurfaceVariant,
                fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                when {
                    vm.cliSessionsBusy -> item { LinearProgressIndicator(Modifier.padding(top = 14.dp).fillMaxWidth()) }
                    vm.cliSessionError != null -> item {
                        Text(vm.cliSessionError.orEmpty(), color = c.error)
                        TextButton({ vm.showCliSessionPicker("codex") }) { Text("重新加载") }
                    }
                    matches.isEmpty() -> item { Text(if (query.isBlank()) "这台服务器还没有 Codex 对话" else "没有匹配的对话",
                        Modifier.padding(vertical = 24.dp), color = c.onSurfaceVariant) }
                    else -> matches.forEach { (group, sessions) ->
                        item { Text(group + "  ·  " + sessions.size, Modifier.padding(start = 10.dp, top = 18.dp, bottom = 8.dp),
                            fontWeight = FontWeight.Medium, color = c.onSurfaceVariant, fontSize = 13.sp) }
                        itemsIndexed(sessions, key = { _,s -> s.id }) { index,session ->
                            val existing = windows.any { it.id == session.windowId }
                            val enabled = !vm.busy && (existing || windows.size < 6)
                            GroupRow(index, sessions.size, enabled, {
                                if (session.running && session.windowId == null) confirm = session
                                else vm.restoreCliSession(session)
                            }) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(session.title.ifBlank { "Codex 对话" }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (session.preview.isNotBlank() && session.preview != session.title)
                                        Text(session.preview, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            color = c.onSurfaceVariant)
                                    Text(session.projectPath, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
                                    Text((if (existing) "已打开  ·  " else if (session.running) "运行中  ·  " else "") +
                                        formatCliSessionTime(session.updatedAt), fontSize = 12.sp, color = c.primary)
                                }
                                if (session.title.isNotBlank()) CopyNameButton(listOf("任务名" to session.title))
                            }
                        }
                    }
                }
            }
        }
    }
    confirm?.let { session ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("接入运行中的对话？") },
            text = { Text("tmux 窗口会共享原进程。普通 SSH 终端会转入持久窗口，原 SSH 连接将停止收发该终端的内容。") },
            confirmButton = { TextButton({ confirm = null; vm.restoreCliSession(session) }) { Text("接入") } },
            dismissButton = { TextButton({ confirm = null }) { Text("取消") } })
    }
}

@Composable
internal fun GroupRow(index: Int, size: Int, enabled: Boolean, open: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val top = if (index == 0) 18.dp else 0.dp
    val bottom = if (index == size-1) 18.dp else 0.dp
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top,top,bottom,bottom))
        .background(c.surface).clickable(enabled = enabled, onClick = open)
        .graphicsLayer { alpha = if (enabled) 1f else .5f }) {
        Row(Modifier.padding(horizontal = 15.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            content()
            Text("›", fontSize = 22.sp, color = c.onSurfaceVariant.copy(alpha = .6f), modifier = Modifier.padding(start = 10.dp))
        }
        if (index != size - 1) HorizontalDivider(Modifier.padding(start = 16.dp), thickness = .5.dp, color = c.outline.copy(alpha = .6f))
    }
}
