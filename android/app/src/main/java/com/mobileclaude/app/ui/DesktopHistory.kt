package com.mobileclaude.app.ui

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Proxy
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.mobileclaude.app.AppViewModel
import com.mobileclaude.app.data.MainTab
import com.mobileclaude.app.handoff.claudeLinkHandoffScanOptions
import com.mobileclaude.app.network.*
import com.mobileclaude.app.security.CredentialVault
import kotlinx.coroutines.*

private const val PAIR_KEY = "desktop_link_v1"

@Composable
internal fun DesktopEntry(open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    GroupRow(0,1,true,open) {
        LabIcon(MainTab.CODEX,colors.primary,Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("桌面对话",fontWeight = FontWeight.SemiBold,fontSize = 17.sp)
            Text("ChatGPT 与本机 Codex",color = colors.onSurfaceVariant,fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesktopHistory(vm: AppViewModel) {
    val context = LocalContext.current
    val connectivity = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    val openDesktop: (URL) -> HttpsURLConnection = remember(connectivity) {
        { url: URL ->
            val active = connectivity?.activeNetwork
            val vpn = active?.takeIf {
                connectivity?.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
            // Respect per-app VPN policy and leave ordinary LAN routing to Android.
            (vpn?.openConnection(url, Proxy.NO_PROXY) ?: url.openConnection(Proxy.NO_PROXY)) as HttpsURLConnection
        }
    }
    val vault = remember { CredentialVault(context.applicationContext) }
    val colors = MaterialTheme.colorScheme
    var pair by remember { mutableStateOf<DesktopPair?>(null) }
    var pending by remember { mutableStateOf<DesktopPair?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("全部") }
    var index by remember { mutableStateOf<DesktopIndex?>(null) }
    var thread by remember { mutableStateOf<DesktopThread?>(null) }
    var messages by remember { mutableStateOf<List<DesktopMessage>>(emptyList()) }
    var live by remember(thread?.id) { mutableStateOf<DesktopTurn?>(null) }
    var offset by remember { mutableIntStateOf(0) }
    var next by remember { mutableStateOf<Int?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { value ->
            pending = runCatching { DesktopPair.parse(value) }.getOrNull()
            if (pending == null) error = "请扫描 Claude Link Desktop 显示的配对码"
        }
    }
    fun openCloud(t: DesktopThread) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(t.cloudUrl()))) }
            .onFailure { error = "无法打开 ChatGPT，请检查浏览器或官方应用" }
    }
    fun back() {
        if (thread != null) {
            thread = null
            offset = 0
            messages = emptyList()
            next = null
            error = null
        } else vm.desktopVisible = false
    }
    LaunchedEffect(reload,thread,offset) {
        busy = true
        error = null
        val selected = thread
        val page = offset
        try {
            val target = pending
            if (target != null) {
                val fresh = withContext(Dispatchers.IO) { target.routedBy(openDesktop).redeem() }
                vault.saveSecret(PAIR_KEY,fresh.encode())
                pair = fresh
                pending = null
                index = null
                query = ""
                category = "全部"
            }
            val active = pair ?: withContext(Dispatchers.IO) {
                vault.loadSecret(PAIR_KEY)?.let { DesktopPair.parse(it.decodeToString()).routedBy(openDesktop) }
            } ?: return@LaunchedEffect
            pair = active
            if (selected == null) {
                if (index == null) index = withContext(Dispatchers.IO) { active.index() }
            } else {
                val result = withContext(Dispatchers.IO) { active.messages(selected,page) }
                messages = result.messages + (if (page == 0) emptyList() else messages)
                next = result.next
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val address = (pending ?: pair)?.let { it.host + ":" + it.port }.orEmpty()
            pending = null
            error = when {
                e is javax.net.ssl.SSLException -> "电脑证书已变化，请重新扫码"
                e is java.io.IOException && e.message?.startsWith("配对已过期") == true -> e.message
                e is java.net.SocketTimeoutException || e is java.net.ConnectException || e is java.net.NoRouteToHostException ->
                    "无法连接 $address 。请确认电脑已开启共享，VPN 允许 Claude Link 访问该地址和端口，Windows 防火墙允许本次连接。"
                else -> "暂时无法读取电脑记录，请检查局域网或 VPN 连接后刷新。"
            }
        } finally { busy = false }
    }
    val rows = remember(index,query,category) {
        index?.threads.orEmpty().filter {
            (category == "全部" || it.kind.equals(category,true)) &&
                (it.title.contains(query.trim(),true) || it.id.contains(query.trim(),true))
        }
    }
    val listState = rememberLazyListState()
    val messagesState = rememberLazyListState()
    LaunchedEffect(query,category) { listState.scrollToItem(0) }
    LaunchedEffect(thread) { messagesState.scrollToItem(0) }
    ModalBottomSheet(onDismissRequest = { vm.desktopVisible = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),containerColor = colors.background) {
        BackHandler { back() }
        Column(Modifier.fillMaxWidth().fillMaxHeight(.93f).imePadding().padding(horizontal = 16.dp)) {
            val selected = thread
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected != null) TextButton({ back() }) { Text("返回") }
                Text(selected?.title ?: "桌面对话", fontSize = if (selected == null) 25.sp else 17.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1,overflow = TextOverflow.Ellipsis,modifier = Modifier.weight(1f))
                if (pair != null) IconButton({
                    if (selected == null) index = null
                    offset = 0
                    reload++
                },enabled = !busy) { Icon(Icons.Default.Refresh,"刷新",tint = colors.primary) }
                TextButton({ vm.desktopVisible = false }) { Text("完成") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = colors.error,fontSize = 14.sp,modifier = Modifier.padding(vertical = 8.dp)) }
            if (selected == null) {
                if (pair == null && !busy) {
                    Text("电脑上打开 Claude Link Desktop，勾选要共享的来源，再点击「开启配对」。手机可通过局域网或 VPN 连接电脑。",color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 18.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ launcher.launch(claudeLinkHandoffScanOptions().setPrompt("扫描电脑上的配对码")) },
                        enabled = !busy) { Text(if (pair == null) "扫码连接电脑" else "重新配对") }
                    Spacer(Modifier.weight(1f))
                    if (pair != null) TextButton({
                        vault.deleteSecret(PAIR_KEY)
                        pair = null
                        index = null
                        query = ""
                        error = null
                    },enabled = !busy) { Text("断开电脑",color = colors.error) }
                }
                if (pair != null) {
                    Text("已配对 · " + pair!!.host + ":" + pair!!.port,
                        color = colors.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
                    SearchBarField(query,"搜索桌面对话") { query = it }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("全部","ChatGPT","Codex").forEach { label ->
                            FilterChip(category == label,{ category = label },{ Text(label) })
                        }
                    }
                    index?.notes?.takeIf { it.isNotBlank() }?.let { Text(it,fontSize = 12.sp,color = colors.onSurfaceVariant) }
                    Text(if (index?.codexChat == true) "Codex 可在此续聊。带 ↗ 的条目在 ChatGPT 打开。" else "带 ↗ 的条目在 ChatGPT 打开，其他条目在此查看。",color = colors.onSurfaceVariant,fontSize = 12.sp)
                    if (rows.isEmpty() && !busy && error == null) Text("没有匹配的对话",Modifier.padding(14.dp))
                    LazyColumn(Modifier.weight(1f),state = listState,contentPadding = PaddingValues(vertical = 12.dp)) {
                        itemsIndexed(rows,key = { _,t -> t.kind + t.id }) { i,t ->
                            GroupRow(i,rows.size,!busy,{
                                if (t.kind == "chatgpt" && !t.readable) openCloud(t) else thread = t
                            }) {
                                Column(Modifier.weight(1f)) {
                                    Text(t.title,fontSize = 16.sp,fontWeight = FontWeight.Medium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                                    Text((if (t.kind=="chatgpt") (if (t.readable) "ChatGPT · 导出记录" else "ChatGPT ↗") else if (index?.codexChat == true) "Codex · 可续聊" else "Codex") + "  ·  " +
                                        formatCliSessionTime(t.updated),color = colors.onSurfaceVariant,fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            } else {
                if (selected.kind == "chatgpt") TextButton({ openCloud(selected) }) { Text("在 ChatGPT 中继续 ↗") }
                val canSend = selected.kind == "codex" && index?.codexChat == true && pair != null
                val visible = remember(messages,live) { withLiveMessages(messages,live) }
                if (visible.isEmpty() && !busy && error == null) Text("暂时没有可显示的历史正文。")
                if (selected.kind == "codex" && !canSend) {
                    Text("只读连接。要发消息，请在新版电脑工具中勾选允许续聊，重新开启配对并扫码。",
                        fontSize = 12.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                }
                LazyColumn(Modifier.weight(1f),state = messagesState,reverseLayout = true,
                    contentPadding = PaddingValues(vertical = 12.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(visible.asReversed(), key = { i,_ -> i }) { _, message ->
                        val mine = message.role == "user"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                            Surface(shape = RoundedCornerShape(18.dp),color = if (mine) colors.primaryContainer else colors.surface,
                                modifier = Modifier.fillMaxWidth(if (mine) .88f else .97f)) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(if (mine) "你" else if (selected.kind == "chatgpt") "ChatGPT" else "Codex",fontSize = 12.sp,fontWeight = FontWeight.Bold)
                                    SelectionContainer { Text(message.text,fontSize = 15.sp,lineHeight = 23.sp) }
                                }
                            }
                        }
                    }
                    next?.let { earlier -> item {
                        TextButton({ offset = earlier; reload++ }, enabled = !busy) { Text("加载更早消息") }
                    } }
                }
                if (canSend) key(selected.id) {
                    DesktopComposer(pair!!,selected,messages,messagesState,live,
                        show = { live = it },onCompleted = {
                            offset = 0
                            reload++
                        })
                }
            }
        }
    }
    pending?.let { target ->
        if (!busy) AlertDialog(onDismissRequest = { pending = null },title = { Text("连接这台电脑？") },
            text = { Text("地址 " + target.host + ":" + target.port + "。只扫描自己电脑生成的二维码。连接最长保留 8 小时。") },
            confirmButton = { TextButton({ reload++ }) { Text("连接") } },
            dismissButton = { TextButton({ pending = null }) { Text("取消") } })
    }
}
