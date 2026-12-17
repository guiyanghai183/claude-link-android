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
    var redeem by remember { mutableStateOf<DesktopPair?>(null) }
    var forget by remember { mutableStateOf(false) }
    var editAddress by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(false) }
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
    LaunchedEffect(retry, busy, editAddress, forget, pending) {
        if (retry && !busy && !editAddress && !forget && pending == null) {
            delay(8000)
            reload++
        }
    }
    LaunchedEffect(reload,thread,offset) {
        retry = false
        busy = true
        error = null
        val selected = thread
        val page = offset
        try {
            val target = redeem
            if (target != null) {
                val fresh = withContext(Dispatchers.IO) { target.routedBy(openDesktop).redeem() }
                vault.saveSecret(PAIR_KEY,fresh.encode())
                pair = fresh
                redeem = null
                index = null
                query = ""
                category = "全部"
            }
            val active = pair ?: withContext(Dispatchers.IO) {
                vault.loadSecret(PAIR_KEY)?.let { DesktopPair.restore(it.decodeToString()).routedBy(openDesktop) }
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
            val address = (redeem ?: pair)?.let { it.host + ":" + it.port }.orEmpty()
            retry = redeem == null && pair != null && e is java.io.IOException &&
                e !is DesktopRejected && e !is javax.net.ssl.SSLException
            redeem = null
            error = when {
                e is javax.net.ssl.SSLException -> "无法核对电脑身份，请检查地址或重新配对"
                e is DesktopRejected -> e.message
                retry -> "暂时连不上 $address，已保留配对，将自动重试。请检查电脑共享和 VPN。"
                e is java.io.IOException -> "无法连接 $address，请检查电脑和 VPN 后重试。"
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
                    if (pair?.persistent == true) TextButton({ editAddress = true },enabled = !busy) { Text("更改地址") }
                    if (pair != null) TextButton({ forget = true },enabled = !busy) { Text("忘记电脑",color = colors.error) }
                }
                if (pair != null) {
                    Text((if (pair!!.persistent) "长期配对 · " else "旧版配对 · ") + pair!!.host + ":" + pair!!.port,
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
                    Text("只读连接。要发消息，请在电脑端暂停共享，勾选允许续聊并恢复共享，再刷新列表。",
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
                                    var selecting by remember(message.text) { mutableStateOf(false) }
                                    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                                        Text(if (mine) "你" else if (selected.kind == "chatgpt") "ChatGPT" else "Codex",
                                            Modifier.weight(1f),fontSize = 12.sp,fontWeight = FontWeight.Bold)
                                        if (!mine) TextButton({ selecting = !selecting },
                                            contentPadding = PaddingValues(horizontal = 8.dp,vertical = 0.dp)) {
                                            Text(if (selecting) "返回排版" else "选译",fontSize = 12.sp)
                                        }
                                    }
                                    if (mine || selecting) {
                                        ReadingText(message.text)
                                    } else {
                                        ReplyMarkdown(message.text)
                                    }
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
    if (forget) AlertDialog(
        onDismissRequest = { forget = false },
        title = { Text("忘记这台电脑？") },
        text = { Text("这会删除手机上的配对凭据。下次连接前，需在电脑端解除原配对并重新扫码。") },
        confirmButton = { TextButton({
            vault.deleteSecret(PAIR_KEY)
            retry = false
            pair = null
            index = null
            error = null
            query = ""
            forget = false
        }) { Text("忘记电脑",color = colors.error) } },
        dismissButton = { TextButton({ forget = false }) { Text("取消") } })
    if (editAddress) pair?.let { old ->
        val scope = rememberCoroutineScope()
        var host by remember { mutableStateOf(old.host) }
        var port by remember { mutableStateOf(old.port.toString()) }
        var checking by remember { mutableStateOf(false) }
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!checking) editAddress = false },
            title = { Text("更改电脑地址") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("只连接已配对的电脑。验证成功后才会保存新地址。",fontSize = 14.sp)
                OutlinedTextField(host,{ host = it },label = { Text("内网或 VPN 地址") },
                    singleLine = true,enabled = !checking)
                OutlinedTextField(port,{ port = it },label = { Text("端口") },
                    singleLine = true,enabled = !checking)
                if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (reason.isNotEmpty()) Text(reason,color = colors.error,fontSize = 13.sp)
            } },
            confirmButton = { TextButton({
                checking = true
                scope.launch {
                    try {
                        val target = old.atAddress(host,port)
                        val updated = withContext(Dispatchers.IO) { target.index() }
                        vault.saveSecret(PAIR_KEY,target.encode())
                        pair = target
                        index = updated
                        error = null
                        retry = false
                        editAddress = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reason = "地址不可用或电脑身份不匹配，原配对已保留。"
                    } finally { checking = false }
                }
            },enabled = !checking) { Text("验证并保存") } },
            dismissButton = { TextButton({ editAddress = false },enabled = !checking) { Text("取消") } })
    }
    pending?.let { target ->
        if (!busy) AlertDialog(onDismissRequest = { pending = null },title = { Text("连接这台电脑？") },
            text = { Text("地址 " + target.host + ":" + target.port + "。请确认是自己的电脑。新版电脑工具会记住这部手机，直至主动解除配对。") },
            confirmButton = { TextButton({ redeem = target; pending = null; reload++ }) { Text("连接") } },
            dismissButton = { TextButton({ pending = null }) { Text("取消") } })
    }
}
