package com.mobileclaude.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.material3.FilterChip
import androidx.activity.compose.rememberLauncherForActivityResult
import com.mobileclaude.app.data.isCurveFile
import com.mobileclaude.app.data.isEventLog
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.mobileclaude.app.AppViewModel
import com.mobileclaude.app.BuildConfig
import com.mobileclaude.app.data.ChatSummary
import com.mobileclaude.app.data.ConnectionStatus
import com.mobileclaude.app.data.GpuInfo
import com.mobileclaude.app.data.GpuQueueJob
import com.mobileclaude.app.data.GpuQueueSnapshot
import com.mobileclaude.app.data.GpuSnapshot
import com.mobileclaude.app.data.MainTab
import com.mobileclaude.app.data.RemoteDirectory
import com.mobileclaude.app.data.RemoteFileEntry
import com.mobileclaude.app.data.ServerProfile
import com.mobileclaude.app.data.TerminalStatus
import com.mobileclaude.app.data.UpdateState
import com.mobileclaude.app.handoff.claudeLinkHandoffScanOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun ClaudeLinkApp(viewModel: AppViewModel) {
    val snackbars = remember { SnackbarHostState() }
    val density = LocalDensity.current
    val keyboardVisible = WindowInsets.ime.getBottom(density) > 0
    val error = viewModel.errorMessage
    LaunchedEffect(error) {
        if (error != null) {
            snackbars.showSnackbar(error)
            viewModel.clearError()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbars) },
        bottomBar = {
            if (!keyboardVisible && viewModel.activeProfile != null) {
                LabTabs(viewModel.selectedTab, viewModel::selectTab)
            }
        },
    ) { contentPadding ->
        val bottomPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding())
        Box(
            Modifier
                .fillMaxSize()
                .padding(bottomPadding)
                .consumeWindowInsets(bottomPadding)
        ) {
            if (viewModel.activeProfile == null) {
                ServerLanding(viewModel)
            } else {
                AnimatedContent(viewModel.selectedTab, label = "main-tabs") { tab ->
                    when (tab) {
                        MainTab.CHATS, MainTab.CODEX -> CodexWindowsScreen(viewModel)
                        MainTab.CURVES, MainTab.FILES -> RemoteFilesScreen(viewModel, tab == MainTab.CURVES)
                        MainTab.GPU -> GpuScreen(viewModel)
                        MainTab.SERVERS -> ServerLanding(viewModel)
                    }
                }
            }
            ReconnectingBanner(viewModel)
        }
    }

    if (viewModel.addServerVisible) {
        AddServerSheet(viewModel)
    }
    if (viewModel.remoteFilePreview != null) {
        RemoteFilePreviewSheet(viewModel)
    }
    if (viewModel.desktopVisible) DesktopHistory(viewModel)
    LifecycleStartEffect(viewModel) {
        viewModel.observeUpdateProgress(true)
        onStopOrDispose { viewModel.observeUpdateProgress(false) }
    }
    if (!viewModel.updateDialogHidden) UpdateDialog(viewModel)
}

@Composable
internal fun ScreenHeader(title: String, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(WindowInsets.statusBars.asPaddingValues())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.7).sp, fontWeight = FontWeight.Bold)
            if (subtitle != null) {
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
        }
        action?.invoke()
    }
}

@Composable
private fun ServerLanding(viewModel: AppViewModel) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = if (BuildConfig.APPLICATION_ID.endsWith(".lab")) "Claude Link Lab" else "Claude Link",
            subtitle = "服务器与连接",
            action = {
                IconButton(onClick = { viewModel.addServerVisible = true }) {
                    Icon(Icons.Default.Add, contentDescription = "添加服务器", tint = AppleBlue)
                }
            },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { DesktopEntry { viewModel.desktopVisible = true } }
            item { TranslationEntry() }
            if (viewModel.profiles.isEmpty()) {
                item { EmptyServersCard { viewModel.addServerVisible = true } }
            }
            items(viewModel.profiles, key = { it.id }) { profile ->
                ServerCard(
                    profile = profile,
                    active = viewModel.activeProfile?.id == profile.id,
                    status = viewModel.connectionStatus,
                    onConnect = { viewModel.connect(profile) },
                    onDisconnect = viewModel::disconnect,
                    onDelete = { viewModel.deleteProfile(profile) },
                )
            }
            if (!BuildConfig.APPLICATION_ID.endsWith(".lab")) item { UpdateSettingsCard(viewModel) }
            item {
                PrivacyCard()
                Spacer(Modifier.height(60.dp))
            }
        }
    }
}

@Composable
private fun UpdateSettingsCard(viewModel: AppViewModel) {
    val state = viewModel.updateState
    val subtitle = when (state) {
        UpdateState.Checking -> "正在检查 GitHub Release…"
        UpdateState.UpToDate -> "已经是最新版本"
        is UpdateState.Available -> "发现新版本 ${state.update.versionName}"
        is UpdateState.Downloading -> state.downloadProgressText()
        is UpdateState.Ready -> "版本 ${state.update.versionName} 已下载"
        is UpdateState.Error -> state.message
        UpdateState.Idle -> "自动检查 GitHub Release"
    }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(13.dp), color = AppleBlue.copy(alpha = 0.11f)) {
                    Text("↻", color = AppleBlue, fontSize = 22.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("版本 ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.SemiBold)
                    Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
                when (state) {
                    UpdateState.Checking -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    is UpdateState.Downloading -> TextButton(onClick = viewModel::cancelDownload) { Text("取消") }
                    is UpdateState.Available -> TextButton(onClick = viewModel::downloadUpdate) { Text("更新") }
                    is UpdateState.Ready -> TextButton(onClick = viewModel::installUpdate) { Text("安装") }
                    else -> TextButton(onClick = { viewModel.checkForUpdates() }) { Text("检查") }
                }
            }
            if (state is UpdateState.Downloading) {
                Spacer(Modifier.height(12.dp))
                UpdateDownloadProgressBar(state)
            }
        }
    }
}

@Composable
private fun UpdateDialog(viewModel: AppViewModel) {
    when (val state = viewModel.updateState) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = viewModel::dismissUpdate,
            title = { Text("发现新版本 ${state.update.versionName}") },
            text = {
                Column {
                    Text("更新包将从 GitHub Release 下载，并在安装前校验 SHA-256。")
                    if (state.update.releaseNotes.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(state.update.releaseNotes, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 9, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            confirmButton = { Button(onClick = viewModel::downloadUpdate) { Text("下载更新") } },
            dismissButton = { TextButton(onClick = viewModel::dismissUpdate) { Text("稍后") } },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = viewModel::dismissUpdate,
            title = { Text("正在下载更新") },
            text = {
                Column {
                    Text("版本 ${state.update.versionName} · 可熄屏或切换应用，返回后确认安装。")
                    Spacer(Modifier.height(12.dp))
                    UpdateDownloadProgressBar(state)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.downloadProgressText(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
            },
            confirmButton = { TextButton(onClick = viewModel::dismissUpdate) { Text("后台下载") } },
            dismissButton = { TextButton(onClick = viewModel::cancelDownload) { Text("取消下载") } },
        )
        is UpdateState.Ready -> AlertDialog(
            onDismissRequest = viewModel::dismissUpdate,
            title = { Text("更新包已就绪") },
            text = { Text("版本 ${state.update.versionName} 已通过 SHA-256 校验。若系统提示授权，请允许安装后返回继续。") },
            confirmButton = { Button(onClick = viewModel::installUpdate) { Text("继续安装") } },
            dismissButton = { TextButton(onClick = viewModel::dismissUpdate) { Text("稍后") } },
        )
        else -> Unit
    }
}

@Composable
private fun UpdateDownloadProgressBar(state: UpdateState.Downloading) {
    val modifier = Modifier
        .fillMaxWidth()
        .height(8.dp)
        .clip(CircleShape)
    val progress = state.progress
    if (progress != null) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = modifier,
            color = AppleBlue,
            trackColor = AppleBlue.copy(alpha = 0.14f),
        )
    } else {
        LinearProgressIndicator(
            modifier = modifier,
            color = AppleBlue,
            trackColor = AppleBlue.copy(alpha = 0.14f),
        )
    }
}

private fun UpdateState.Downloading.downloadProgressText(): String {
    val downloaded = downloadedBytes.coerceAtLeast(0L).remoteFileSize()
    if (waiting) return "等待系统调度或网络恢复 · 已下载 $downloaded"
    val total = totalBytes?.takeIf { it > 0L }?.remoteFileSize()
    return if (total != null) {
        "正在下载 ${update.versionName} · $downloaded / $total · ${percent ?: 0}%"
    } else {
        "正在下载 ${update.versionName} · 已下载 $downloaded"
    }
}

@Composable
private fun EmptyServersCard(onAdd: () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(shape = CircleShape, color = AppleBlue.copy(alpha = 0.12f)) {
                LabIcon(MainTab.SERVERS, AppleBlue, Modifier.padding(18.dp).size(36.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text("连接你的服务器", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(
                "首次使用密码验证，随后通过这台手机的独立密钥登录。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 10.dp),
            )
            Button(onClick = onAdd, shape = RoundedCornerShape(14.dp)) { Text("添加服务器") }
        }
    }
}

@Composable
private fun ServerCard(
    profile: ServerProfile,
    active: Boolean,
    status: ConnectionStatus,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(if (active) Mint.copy(alpha = 0.17f) else AppleBlue.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) { LabIcon(MainTab.SERVERS, if (active) Mint else MaterialTheme.colorScheme.primary, Modifier.size(26.dp)) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(profile.name, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                    Text(
                        "${profile.username}@${profile.host}:${profile.port}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                }
                if (!active) {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (profile.fingerprint.isNotBlank()) {
                Text(
                    profile.fingerprint,
                    modifier = Modifier.padding(top = 14.dp),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(16.dp))
            if (active) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(10.dp), color = Mint.copy(alpha = 0.14f)) {
                        Text(if (status is ConnectionStatus.Connected) "已加密连接" else "连接中", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDisconnect) { Text("断开") }
                }
            } else {
                Button(
                    onClick = onConnect,
                    enabled = status !is ConnectionStatus.Connecting,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(if (status is ConnectionStatus.Connecting) status.message else "连接")
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除服务器？") },
            text = { Text("会同时删除手机中为该服务器保存的加密私钥。服务器项目不会受影响。") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun PrivacyCard() {
    Surface(shape = RoundedCornerShape(20.dp), color = AppleBlue.copy(alpha = 0.08f)) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.Top) {
            LabIcon(MainTab.SERVERS, MaterialTheme.colorScheme.primary, Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text("连接保持私密", fontWeight = FontWeight.SemiBold)
                Text(
                    "实验服务仅监听服务器本机地址，手机通过 SSH 隧道访问。密码不会保存在应用中。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddServerSheet(viewModel: AppViewModel) {
    var name by rememberSaveable { mutableStateOf("实验服务器") }
    var host by rememberSaveable { mutableStateOf("172.18.40.74") }
    var port by rememberSaveable { mutableStateOf("22") }
    var username by rememberSaveable { mutableStateOf("gyhai") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = { if (!viewModel.busy && viewModel.profiles.isNotEmpty()) viewModel.addServerVisible = false },
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("添加服务器", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("首次连接成功后会自动切换为免密码密钥登录。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(name, { name = it }, label = { Text("名称") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(host, { host = it }, label = { Text("IP 地址") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(username, { username = it }, label = { Text("用户名") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(
                    port,
                    { port = it.filter(Char::isDigit).take(5) },
                    label = { Text("端口") },
                    modifier = Modifier.width(110.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            OutlinedTextField(
                password,
                { password = it },
                label = { Text("首次登录密码") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        PasswordEye(visible = passwordVisible)
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            val connecting = viewModel.connectionStatus as? ConnectionStatus.Connecting
            AnimatedVisibility(connecting != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(connecting?.message.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Button(
                onClick = { viewModel.enroll(name, host, port.toIntOrNull() ?: 22, username, password) },
                enabled = !viewModel.busy && host.isNotBlank() && username.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("连接并启用免密登录") }
        }
    }
}

@Composable
private fun PasswordEye(visible: Boolean) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    Canvas(Modifier.size(22.dp)) {
        drawOval(color = color, style = Stroke(width = 1.8.dp.toPx()))
        drawCircle(color = color, radius = 3.dp.toPx(), center = center)
        if (!visible) {
            drawLine(
                color = surfaceColor,
                start = androidx.compose.ui.geometry.Offset(2.dp.toPx(), 20.dp.toPx()),
                end = androidx.compose.ui.geometry.Offset(20.dp.toPx(), 2.dp.toPx()),
                strokeWidth = 4.dp.toPx(),
            )
            drawLine(
                color = color,
                start = androidx.compose.ui.geometry.Offset(2.dp.toPx(), 20.dp.toPx()),
                end = androidx.compose.ui.geometry.Offset(20.dp.toPx(), 2.dp.toPx()),
                strokeWidth = 1.8.dp.toPx(),
            )
        }
    }
}

@Composable
internal fun VideoPlayerCard(url: String, title: String) {
    val context = LocalContext.current
    var retryKey by remember(url) { mutableStateOf(0) }
    var playerError by remember(url, retryKey) { mutableStateOf<String?>(null) }
    val player = remember(url, retryKey) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            prepare()
        }
    }
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playerError = error.localizedMessage?.take(160) ?: "视频源暂时无法播放"
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    Surface(shape = RoundedCornerShape(14.dp), color = Color.Black, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))) {
        Column {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        this.player = player
                        useController = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                },
                update = { it.player = player },
                modifier = Modifier.fillMaxWidth().height(220.dp),
            )
            Text(title, color = Color.White.copy(alpha = 0.82f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            playerError?.let { error ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text("无法播放：$error", color = Color(0xFFFF9F9F), fontSize = 11.sp)
                    Row {
                        TextButton(onClick = { retryKey += 1 }) { Text("重试") }
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            },
                        ) { Text("外部打开") }
                        TextButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Claude Link 视频", url))
                            },
                        ) { Text("复制链接") }
                    }
                }
            }
        }
    }
}

internal const val TERMINAL_INPUT_MIN_HEIGHT_DP = 56

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ReconnectingBanner(viewModel: AppViewModel) {
    val reconnecting = viewModel.connectionStatus as? ConnectionStatus.Connecting
    AnimatedVisibility(
        visible = viewModel.activeProfile != null && reconnecting != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 5.dp,
            modifier = Modifier
                .padding(WindowInsets.statusBars.asPaddingValues())
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = AppleBlue,
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    reconnecting?.message.orEmpty(),
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun ServerAbsolutePathInput(
    value: String,
    onValueChange: (String) -> Unit,
    suggestions: List<RemoteDirectory>,
    onGo: () -> Unit,
    onSuggestionSelected: (RemoteDirectory) -> Unit,
    enabled: Boolean = true,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text("服务器绝对路径") },
                placeholder = { Text("例如 /sdc") },
                supportingText = {
                    Text(
                        if (suggestions.isEmpty()) "输入时自动联想有权限进入的服务器目录"
                        else "点选联想结果可直接进入目录",
                        fontSize = 10.sp,
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (enabled && value.isNotBlank()) onGo() }),
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
            AnimatedVisibility(suggestions.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(15.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
                ) {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        suggestions.take(6).forEach { suggestion ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSuggestionSelected(suggestion) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Default.Home,
                                    contentDescription = null,
                                    tint = AppleBlue,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        suggestion.name,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        suggestion.path,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text("进入", color = AppleBlue, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(
            onClick = onGo,
            enabled = enabled && value.isNotBlank(),
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("前往")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteFilePreviewSheet(viewModel: AppViewModel) {
    val entry = viewModel.remoteFilePreview ?: return
    var showRaw by rememberSaveable(entry.path) { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = viewModel::dismissRemoteFilePreview,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .padding(start = 16.dp, end = 16.dp, bottom = 18.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(entry.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${entry.size.remoteFileSize()} · ${entry.mimeType.ifBlank { "未知格式" }}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                    )
                }
                if (entry.isCurveFile() && !entry.isEventLog()) {
                    TextButton(onClick = {
                        showRaw = !showRaw
                        viewModel.openRemoteFile(entry, raw = showRaw)
                    }) { Text(if (showRaw) "曲线" else "原文") }
                }
                IconButton(onClick = viewModel::dismissRemoteFilePreview) {
                    Icon(Icons.Default.Close, contentDescription = "关闭预览")
                }
            }
            Spacer(Modifier.height(10.dp))
            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f),
                shape = RoundedCornerShape(20.dp),
                color = if (entry.isImageFile() || entry.isVideoFile()) Color.Black else MaterialTheme.colorScheme.surface,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when {
                        entry.isCurveFile() && !showRaw -> CurveViewer(viewModel, entry)
                        viewModel.remoteFilePreviewBusy -> CircularProgressIndicator()
                        viewModel.remoteFilePreviewError != null -> {
                            Text(
                                viewModel.remoteFilePreviewError.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(22.dp),
                            )
                        }
                        entry.isImageFile() && viewModel.remoteFilePreviewBitmap != null -> {
                            ZoomablePlot(viewModel.remoteFilePreviewBitmap!!, entry.name)
                        }
                        entry.isVideoFile() -> {
                            viewModel.remoteFileContentUrl(entry.path)?.let { url ->
                                Box(Modifier.fillMaxWidth().padding(8.dp)) {
                                    VideoPlayerCard(url, entry.name)
                                }
                            } ?: Text("服务器连接已断开", color = Color.White)
                        }
                        entry.isTextFile() && viewModel.remoteFilePreviewText != null -> {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                            ) {
                                item {
                                    ReadingText(viewModel.remoteFilePreviewText.orEmpty(),font = 12,
                                        monospace = true,formulas = false)
                                }
                            }
                        }
                        else -> {
                            Column(
                                Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("▤", color = AppleBlue, fontSize = 42.sp)
                                Spacer(Modifier.height(10.dp))
                                Text("此格式暂不支持直接预览", fontWeight = FontWeight.Bold)
                                Text(
                                    "文件仍保存在服务器中",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            SelectionContainer {
                Text(
                    entry.path,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun RemoteFileEntry.isImageFile(): Boolean = mimeType.startsWith("image/") &&
    name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

internal fun RemoteFileEntry.isVideoFile(): Boolean = mimeType.startsWith("video/") ||
    name.substringAfterLast('.', "").lowercase() in setOf("mp4", "webm", "mov", "m4v", "mkv", "3gp")

internal fun RemoteFileEntry.isTextFile(): Boolean = mimeType.startsWith("text/") ||
    name.substringAfterLast('.', "").lowercase() in setOf(
        "txt", "md", "log", "csv", "tsv", "json", "jsonl", "ndjson", "xml", "yaml", "yml",
        "py", "kt", "java", "js", "ts", "tsx", "jsx", "html", "css", "sh", "ini", "cfg",
    )

internal fun Long.remoteFileSize(): String = when {
    this < 0L -> "—"
    this >= 1024L * 1024L * 1024L -> "${oneDecimal(this / (1024.0 * 1024.0 * 1024.0))} GB"
    this >= 1024L * 1024L -> "${oneDecimal(this / (1024.0 * 1024.0))} MB"
    this >= 1024L -> "${oneDecimal(this / 1024.0)} KB"
    else -> "$this B"
}

private fun oneDecimal(value: Double): String {
    val tenths = (value * 10.0).roundToInt()
    return "${tenths / 10}.${kotlin.math.abs(tenths % 10)}"
}

private val NvidiaGreen = Color(0xFF76B900)
private val QueueOrange = Color(0xFFFF9F0A)

private enum class ComputeSection { GPUQ, NVIDIA }

@Composable
private fun GpuScreen(viewModel: AppViewModel) {
    var sectionName by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(sectionName != null) { sectionName = null }
    val section = sectionName?.let { name -> ComputeSection.entries.firstOrNull { it.name == name } }
    LifecycleStartEffect(viewModel) {
        viewModel.startGpuMonitoring()
        onStopOrDispose { viewModel.stopGpuMonitoring() }
    }
    val snapshot = viewModel.gpuSnapshot
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = when (section) {
                ComputeSection.GPUQ -> "GPUQ 任务"
                ComputeSection.NVIDIA -> "NVIDIA 显卡"
                null -> "算力"
            },
            subtitle = when (section) {
                ComputeSection.GPUQ -> "运行与排队任务 · 每 2 秒更新"
                ComputeSection.NVIDIA -> "显卡遥测与计算进程 · 每 2 秒更新"
                null -> "${viewModel.activeProfile?.name.orEmpty()} · 每 2 秒更新"
            },
            action = {
                IconButton(onClick = viewModel::refreshGpuStatus, enabled = !viewModel.gpuBusy) {
                    if (viewModel.gpuBusy && snapshot == null) {
                        CircularProgressIndicator(Modifier.size(21.dp), strokeWidth = 2.dp, color = NvidiaGreen)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新算力与队列状态", tint = NvidiaGreen)
                    }
                }
            },
        )
        AnimatedContent(
            targetState = section,
            label = "compute-section",
            modifier = Modifier.weight(1f),
        ) { selectedSection ->
            when {
                snapshot == null && viewModel.gpuBusy -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = NvidiaGreen)
                            Spacer(Modifier.height(12.dp))
                            Text("正在读取算力与队列状态…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                snapshot == null -> GpuUnavailableCard(viewModel.gpuError ?: "暂时没有读取到服务器算力状态")
                selectedSection == ComputeSection.GPUQ -> GpuQueueDetail(
                    snapshot = snapshot,
                    error = viewModel.gpuError,
                    onBack = { sectionName = null },
                )
                selectedSection == ComputeSection.NVIDIA -> NvidiaDetail(
                    snapshot = snapshot,
                    error = viewModel.gpuError,
                    onBack = { sectionName = null },
                )
                else -> ComputeSectionPicker(
                    snapshot = snapshot,
                    error = viewModel.gpuError,
                    onSelect = { sectionName = it.name },
                )
            }
        }
    }
}

@Composable
private fun ComputeSectionPicker(
    snapshot: GpuSnapshot,
    error: String?,
    onSelect: (ComputeSection) -> Unit,
) {
    val running = snapshot.queue.jobs.count { it.status == "running" }
    val queued = snapshot.queue.jobs.count { it.status == "queued" }
    val processCount = snapshot.gpus.sumOf { it.processes.size }
    val averageLoad = snapshot.gpus.mapNotNull { it.gpuUtilizationPercent }
        .takeIf { it.isNotEmpty() }
        ?.average()
        ?.roundToInt()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        item {
            ComputeSectionCard(
                badge = "GPUQ",
                title = "任务队列",
                subtitle = "查看正在运行和等待分配的任务",
                status = if (snapshot.queue.available) {
                    "${snapshot.queue.jobs.size} 个活动任务"
                } else {
                    "当前不可用"
                },
                metrics = "运行 $running  ·  排队 $queued",
                accent = QueueOrange,
                onClick = { onSelect(ComputeSection.GPUQ) },
            )
        }
        item {
            ComputeSectionCard(
                badge = "NVIDIA",
                title = "显卡状态",
                subtitle = "查看负载、显存、温度与计算进程",
                status = if (snapshot.available) "${snapshot.gpus.size} 张显卡" else "当前不可用",
                metrics = "平均负载 ${averageLoad?.let { "$it%" } ?: "—"}  ·  进程 $processCount",
                accent = NvidiaGreen,
                onClick = { onSelect(ComputeSection.NVIDIA) },
            )
        }
        error?.let { message -> item { RefreshFailureText(message) } }
        item {
            Text(
                "只读监控 · gpuq list 与 nvidia-smi",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ComputeSectionCard(
    badge: String, title: String, subtitle: String, status: String,
    metrics: String, accent: Color, onClick: () -> Unit,
) {
    Surface(onClick = onClick, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(19.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = accent.copy(alpha = .14f), shape = RoundedCornerShape(12.dp)) {
                    LabIcon(if (badge == "GPUQ") MainTab.FILES else MainTab.GPU, accent, Modifier.padding(9.dp).size(23.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(badge, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                }
                Text(status, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("  ›", fontSize = 22.sp, color = MaterialTheme.colorScheme.outline)
            }
            Text(metrics, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GpuQueueDetail(snapshot: GpuSnapshot, error: String?, onBack: () -> Unit) {
    val queue = snapshot.queue
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        item { ComputeBackRow(onBack) }
        item { GpuQueueSummaryCard(queue) }
        when {
            !queue.available -> item {
                ComputeMessageCard(queue.message ?: "gpuq 队列当前不可用", QueueOrange)
            }
            queue.jobs.isEmpty() -> item {
                ComputeMessageCard("当前没有正在运行或排队中的 gpuq 任务", NvidiaGreen)
            }
            else -> items(queue.jobs, key = { it.id }) { job -> GpuQueueJobCard(job) }
        }
        error?.let { message -> item { RefreshFailureText(message) } }
        item {
            ComputeReadOnlyNote(
                "本页只读调用 gpuq list；任务 CPU 统计主 PID 与全部子进程，100% 表示占满 1 个逻辑核。不会提交、取消或修改队列任务。"
            )
        }
    }
}

@Composable
private fun NvidiaDetail(snapshot: GpuSnapshot, error: String?, onBack: () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ComputeBackRow(onBack) }
        if (snapshot.available) {
            item { GpuSummaryCard(snapshot) }
            items(snapshot.gpus, key = { it.uuid.ifBlank { it.index.toString() } }) { gpu ->
                GpuDeviceCard(gpu, snapshot.processesAvailable)
            }
        } else {
            item { GpuTelemetryUnavailableCard(snapshot.message ?: "这台服务器没有可用的 NVIDIA GPU") }
        }
        error?.let { message -> item { RefreshFailureText(message) } }
        item { ComputeReadOnlyNote("本页只读调用 nvidia-smi，不会控制显卡或结束计算进程。") }
    }
}

@Composable
private fun ComputeBackRow(onBack: () -> Unit) {
    TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)) {
        Icon(Icons.Default.ArrowBack, contentDescription = null, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(5.dp))
        Text("返回算力选择")
    }
}

@Composable
private fun ComputeMessageCard(message: String, accent: Color) {
    Surface(shape = RoundedCornerShape(18.dp), color = accent.copy(alpha = 0.08f)) {
        Text(
            message,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth().padding(15.dp),
        )
    }
}

@Composable
private fun RefreshFailureText(message: String) {
    Text(
        "最近一次刷新失败：$message",
        color = MaterialTheme.colorScheme.error,
        fontSize = 11.sp,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun ComputeReadOnlyNote(message: String) {
    Text(
        message,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 11.sp,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
private fun GpuUnavailableCard(message: String) {
    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(shape = CircleShape, color = NvidiaGreen.copy(alpha = 0.14f)) {
                    Text("算力", color = NvidiaGreen, fontWeight = FontWeight.Bold, modifier = Modifier.padding(14.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text("算力状态不可用", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(6.dp))
                Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun GpuTelemetryUnavailableCard(message: String) {
    Surface(shape = RoundedCornerShape(23.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(12.dp), color = NvidiaGreen.copy(alpha = 0.14f)) {
                Text(
                    "GPU",
                    color = NvidiaGreen,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("NVIDIA 遥测不可用", fontWeight = FontWeight.Bold)
                Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun GpuQueueSummaryCard(queue: GpuQueueSnapshot) {
    val running = queue.jobs.count { it.status == "running" }
    val queued = queue.jobs.count { it.status == "queued" }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF20140A), Color(0xFF3C2410), Color(0xFF17120D))
                )
            )
            .padding(20.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(if (queue.available) QueueOrange else Color.Gray))
                Spacer(Modifier.width(8.dp))
                Text(if (queue.available) "LIVE" else "OFFLINE", color = QueueOrange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(
                    queue.timestamp.substringAfter('T', queue.timestamp).take(8),
                    color = Color.White.copy(alpha = 0.58f),
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.height(15.dp))
            Text("GPUQ 任务队列", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 23.sp)
            Text(
                "只显示正在运行和等待分配的任务",
                color = Color.White.copy(alpha = 0.62f),
                fontSize = 11.sp,
            )
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                GpuSummaryMetric(running.toString(), "运行中")
                GpuSummaryMetric(queued.toString(), "排队中")
                GpuSummaryMetric(queue.jobs.size.toString(), "活动任务")
            }
        }
    }
}

@Composable
private fun GpuQueueJobCard(job: GpuQueueJob) {
    val isRunning = job.status == "running"
    val statusColor = if (isRunning) NvidiaGreen else WarmOrange
    val statusLabel = when (job.status) {
        "running" -> "运行中"
        "queued" -> "排队中"
        else -> job.status.ifBlank { "未知" }
    }
    val gpuPlacement = if (job.gpuIndices.isBlank()) "待分配" else job.gpuIndices
    val cpuUsage = when {
        job.cpuPercent != null -> buildString {
            append(job.cpuPercent)
            append('%')
            job.cpuCores?.let { cores -> append(" · ").append(cores).append(" 核") }
        }
        isRunning -> "暂不可用"
        else -> "待运行"
    }
    val unavailableRate = "—"
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = statusColor.copy(alpha = 0.075f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                Spacer(Modifier.width(7.dp))
                Text(statusLabel, color = statusColor, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                Spacer(Modifier.weight(1f))
                Text("#${job.id}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
            }
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    job.name.ifBlank { "任务 ${job.id}" },
                    modifier = Modifier.weight(1f),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (job.name.isNotBlank()) CopyNameButton(listOf("任务名" to queueTaskName(job.name)))
            }
            Spacer(Modifier.height(9.dp))
            GpuQueueMetricRow(
                leftLabel = "GPU / 申请数",
                leftValue = "$gpuPlacement / ${job.gpuCount} 张",
                rightLabel = "PID",
                rightValue = job.pid?.toString() ?: "—",
            )
            GpuQueueMetricRow(
                leftLabel = "任务 CPU",
                leftValue = cpuUsage,
                rightLabel = "优先级",
                rightValue = job.priority.toString(),
                emphasized = true,
            )
            GpuQueueMetricRow(
                leftLabel = "磁盘读取",
                leftValue = job.diskReadRate.ifBlank { unavailableRate },
                rightLabel = "磁盘写入",
                rightValue = job.diskWriteRate.ifBlank { unavailableRate },
            )
            GpuQueueMetricRow(
                leftLabel = "TCP 接收",
                leftValue = job.tcpReceiveRate.ifBlank { unavailableRate },
                rightLabel = "TCP 发送",
                rightValue = job.tcpSendRate.ifBlank { unavailableRate },
            )
            GpuQueueMetricRow(
                leftLabel = "已等待",
                leftValue = job.waited.ifBlank { "—" },
                rightLabel = "已运行",
                rightValue = job.running.ifBlank { "—" },
            )
        }
    }
}

@Composable
private fun GpuQueueMetricRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
    emphasized: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GpuQueueMetric(leftLabel, leftValue, emphasized, Modifier.weight(1f))
        GpuQueueMetric(rightLabel, rightValue, false, Modifier.weight(1f))
    }
}

@Composable
private fun GpuQueueMetric(
    label: String,
    value: String,
    emphasized: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 9.sp,
            maxLines = 1,
        )
        Text(
            value,
            color = if (emphasized) NvidiaGreen else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GpuSummaryCard(snapshot: GpuSnapshot) {
    val gpus = snapshot.gpus
    val averageUtil = gpus.mapNotNull { it.gpuUtilizationPercent }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    val usedMemory = gpus.mapNotNull { it.memoryUsedMiB }.sum()
    val totalMemory = gpus.mapNotNull { it.memoryTotalMiB }.sum()
    val totalPower = gpus.mapNotNull { it.powerDrawW }.sum()
    val shape = RoundedCornerShape(26.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF101510), Color(0xFF1D2B13), Color(0xFF111411))
                )
            )
            .padding(20.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(NvidiaGreen))
                Spacer(Modifier.width(8.dp))
                Text("LIVE", color = NvidiaGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(
                    snapshot.timestamp.substringAfter('T', snapshot.timestamp).take(8),
                    color = Color.White.copy(alpha = 0.58f),
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text("${gpus.size} × NVIDIA", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            Text(
                "驱动 ${snapshot.driverVersion.ifBlank { "未知" }}",
                color = Color.White.copy(alpha = 0.64f),
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                GpuSummaryMetric(averageUtil?.let { "${it.roundToInt()}%" } ?: "—", "平均负载")
                GpuSummaryMetric(
                    if (totalMemory > 0f) "${usedMemory.gibText()} / ${totalMemory.gibText()}" else "—",
                    "显存 GiB",
                )
                GpuSummaryMetric(
                    if (totalPower > 0f) "${totalPower.roundToInt()} W" else "—",
                    "总功耗",
                )
            }
        }
    }
}

@Composable
private fun GpuSummaryMetric(value: String, label: String) {
    Column {
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(label, color = Color.White.copy(alpha = 0.56f), fontSize = 10.sp)
    }
}

@Composable
private fun GpuDeviceCard(gpu: GpuInfo, processesAvailable: Boolean) {
    val gpuLoad = gpu.gpuUtilizationPercent?.coerceIn(0f, 100f)
    val memoryRatio = if (
        gpu.memoryUsedMiB != null && gpu.memoryTotalMiB != null && gpu.memoryTotalMiB > 0f
    ) {
        (gpu.memoryUsedMiB / gpu.memoryTotalMiB * 100f).coerceIn(0f, 100f)
    } else {
        gpu.memoryUtilizationPercent?.coerceIn(0f, 100f)
    }
    val temperatureColor = if ((gpu.temperatureC ?: 0f) >= 80f) WarmOrange else NvidiaGreen
    Surface(shape = RoundedCornerShape(23.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(12.dp), color = NvidiaGreen.copy(alpha = 0.14f)) {
                    Text(
                        "GPU ${gpu.index}",
                        color = NvidiaGreen,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(gpu.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(
                            gpu.performanceState,
                            gpu.driverVersion.takeIf { it.isNotBlank() }?.let { "驱动 $it" },
                        ).joinToString(" · "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.sp,
                    )
                }
                Text(
                    gpuLoad?.let { "${it.roundToInt()}%" } ?: "—",
                    color = NvidiaGreen,
                    fontWeight = FontWeight.Bold,
                    fontSize = 25.sp,
                )
            }
            Spacer(Modifier.height(16.dp))
            GpuMetricBar("核心负载", gpuLoad?.let { "${it.roundToInt()}%" } ?: "不可用", gpuLoad, NvidiaGreen)
            Spacer(Modifier.height(11.dp))
            GpuMetricBar(
                "显存",
                if (gpu.memoryUsedMiB != null && gpu.memoryTotalMiB != null) {
                    "${gpu.memoryUsedMiB.gibText()} / ${gpu.memoryTotalMiB.gibText()} GiB"
                } else {
                    "不可用"
                },
                memoryRatio,
                AppleBlue,
            )
            Spacer(Modifier.height(15.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                GpuMetricChip(
                    "温度",
                    gpu.temperatureC?.let { "${it.roundToInt()}°C" } ?: "—",
                    temperatureColor,
                    Modifier.weight(1f),
                )
                GpuMetricChip(
                    "功耗",
                    gpu.powerDrawW?.let { "${it.roundToInt()} W" } ?: "—",
                    WarmOrange,
                    Modifier.weight(1f),
                )
                GpuMetricChip(
                    "风扇",
                    gpu.fanSpeedPercent?.let { "${it.roundToInt()}%" } ?: "—",
                    Color(0xFF6E8EF7),
                    Modifier.weight(1f),
                )
            }
            if (gpu.graphicsClockMHz != null || gpu.memoryClockMHz != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "核心 ${gpu.graphicsClockMHz?.roundToInt()?.let { "$it MHz" } ?: "—"}  ·  " +
                        "显存 ${gpu.memoryClockMHz?.roundToInt()?.let { "$it MHz" } ?: "—"}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                )
            }
            HorizontalDivider(
                Modifier.padding(vertical = 14.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
            )
            Text("计算进程", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            when {
                !processesAvailable -> Text(
                    "当前驱动未提供进程信息",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                )
                gpu.processes.isEmpty() -> Text(
                    "当前没有占用显存的计算进程",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                )
                else -> gpu.processes.forEach { process ->
                    Surface(
                        shape = RoundedCornerShape(13.dp),
                        color = NvidiaGreen.copy(alpha = 0.065f),
                        modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    process.name,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    buildList {
                                        add("PID ${process.pid}")
                                        process.user.takeIf { it.isNotBlank() }?.let { add("用户 $it") }
                                        process.running.takeIf { it.isNotBlank() }?.let { add("已运行 $it") }
                                    }.joinToString(" · "),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                process.memoryUsedMiB?.let { "${it.gibText()} GiB" } ?: "—",
                                color = NvidiaGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GpuMetricBar(label: String, value: String, percent: Float?, color: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp),
        )
        LinearProgressIndicator(
            progress = { ((percent ?: 0f) / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f).height(7.dp).clip(CircleShape),
            color = color,
            trackColor = color.copy(alpha = 0.13f),
        )
        Text(value, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 9.dp))
    }
}

@Composable
private fun GpuMetricChip(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(13.dp), color = color.copy(alpha = 0.10f)) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 8.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp)
            Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}

private fun Float.gibText(): String {
    val tenths = (this / 1024f * 10f).roundToInt()
    return "${tenths / 10}.${kotlin.math.abs(tenths % 10)}"
}

@Composable
private fun CodexWindowsScreen(viewModel: AppViewModel) {
    val context = LocalContext.current
    val windows = viewModel.codexWindows
    val active = viewModel.activeCodexWindow
    var actionsExpanded by remember { mutableStateOf(false) }
    var windowsExpanded by remember { mutableStateOf(false) }
    var desktopCommandCopied by remember(active?.id) { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ChatSummary?>(null) }
    val handoffScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(viewModel::previewCodexHandoff)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(WindowInsets.statusBars.asPaddingValues())
                .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                TextButton(
                    onClick = { actionsExpanded = false; windowsExpanded = true },
                    enabled = windows.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "切换 Codex 对话" },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                        Text(
                            active?.let { if (it.title.startsWith(it.cliLabel)) it.title else "${it.cliLabel} · ${it.title}" }
                                ?: if (windows.isEmpty()) "Codex" else "选择窗口",
                            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            (if (active?.sharedTerminalTarget != null) "共享原终端 · " else "") + "${viewModel.activeProfile?.name.orEmpty()} · ${windows.size}/6",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(
                    expanded = windowsExpanded,
                    onDismissRequest = { windowsExpanded = false },
                    modifier = Modifier.heightIn(max = 320.dp),
                ) {
                    windows.sortedBy { it.title }.forEach { window ->
                        DropdownMenuItem(
                            text = { Text(
                                if (window.title.startsWith(window.cliLabel)) window.title else "${window.cliLabel} · ${window.title}",
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (window.id == active?.id) FontWeight.Bold else FontWeight.Normal,
                            ) },
                            onClick = { windowsExpanded = false; viewModel.openCodexWindow(window.id) },
                            trailingIcon = { if (window.id == active?.id) Text("当前", color = AppleBlue, fontSize = 12.sp) },
                        )
                    }
                }
            }
            TextButton(onClick = { viewModel.showCliSessionPicker("codex") }, enabled = !viewModel.busy) {
                Text("切换会话", fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = viewModel::createCodexWindow, enabled = windows.size < 6 && !viewModel.busy) {
                Icon(Icons.Default.Add, contentDescription = "新对话", tint = MaterialTheme.colorScheme.primary)
            }
            Box {
                IconButton(onClick = { windowsExpanded = false; actionsExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "对话选项")
                }
                DropdownMenu(expanded = actionsExpanded, onDismissRequest = { actionsExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("扫码接力") },
                        enabled = windows.size < 6 && !viewModel.busy,
                        onClick = { actionsExpanded = false; handoffScanner.launch(claudeLinkHandoffScanOptions()) },
                    )
                    if (active != null && active.title.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text("复制任务名") },
                            onClick = { actionsExpanded = false; copyName(context, "任务名", active.title) },
                        )
                    }
                    if (active?.sharedTerminalTarget != null) {
                        DropdownMenuItem(
                            text = { Text(if (desktopCommandCopied) "已复制桌面连接" else "复制桌面连接") },
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText(
                                    "共享终端桌面连接", "tmux attach-session -t '=${active.sharedTerminalTarget}'",
                                ))
                                desktopCommandCopied = true
                            },
                        )
                    }
                    if (active != null) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (active.sharedTerminalTarget != null) "移除当前窗口" else "删除当前窗口",
                                color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            enabled = !viewModel.busy,
                            onClick = { actionsExpanded = false; deleteTarget = active },
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f))

        if (active == null) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(shape = RoundedCornerShape(23.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = .10f)) {
                    LabIcon(MainTab.CODEX, MaterialTheme.colorScheme.primary, Modifier.padding(19.dp).size(40.dp))
                }
                Spacer(Modifier.height(20.dp))
                Text("Codex", fontWeight = FontWeight.Bold, fontSize = 30.sp)
                Text(viewModel.activeProfile?.name.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(24.dp))
                Button(viewModel::createCodexWindow, enabled = !viewModel.busy && windows.size < 6,
                    modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                    Text("新对话", fontSize = 16.sp)
                }
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { viewModel.showCliSessionPicker("codex") }, enabled = !viewModel.busy) {
                    Text("继续历史对话", fontSize = 16.sp)
                }
            }
        } else {
            androidx.compose.runtime.key(active.id) { CodexTerminalPane(viewModel, active) }
        }
    }

    if (viewModel.cliSessionPickerMode != null) HistorySheet(viewModel)

    deleteTarget?.let { window ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(if (window.sharedTerminalTarget != null) "移除 ${window.title}？" else "删除 ${window.title}？") },
            text = { Text(
                if (window.sharedTerminalTarget != null)
                    "仅移除手机窗口入口，原终端继续运行；之后可从已有对话列表再次接入。"
                else "该窗口中的 ${window.cliLabel} 会结束；服务器上的项目文件和已有对话记录会保留。"
            ) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    viewModel.deleteCodexWindow(window.id)
                }) { Text(if (window.sharedTerminalTarget != null) "移除" else "删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }

    viewModel.pendingCodexHandoff?.let { handoff ->
        AlertDialog(
            onDismissRequest = viewModel::dismissCodexHandoff,
            title = { Text("接力到新的 Codex 窗口？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${handoff.source} · ${handoff.title}",
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (handoff.threadId == null) {
                            "将在当前服务器新建窗口，并用下面的摘要继续。"
                        } else {
                            "如果当前服务器存在原会话，将恢复原会话；否则用下面的摘要新建会话。"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                    SelectionContainer {
                        Text(
                            handoff.handoff,
                            modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                            fontSize = 12.sp,
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = viewModel::acceptCodexHandoff, enabled = !viewModel.busy) {
                    Text("继续回答")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissCodexHandoff) { Text("取消") }
            },
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.CodexTerminalPane(
    viewModel: AppViewModel,
    window: ChatSummary,
) {
    var input by remember(window.id) { mutableStateOf(TextFieldValue(viewModel.codexDraft(window.id))) }
    val status = viewModel.codexTerminalStatus
    val connected = status is TerminalStatus.Connected
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var reading by rememberSaveable(window.id) { mutableStateOf(false) }
    if (window.mode == "codex") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!reading, { reading = false }, { Text("实时终端") })
            FilterChip(reading, {
                keyboardController?.hide()
                focusManager.clearFocus(force = true)
                reading = true
            }, { Text("对话记录") })
        }
        if (reading) {
            BackHandler { reading = false }
            ServerTranscript(viewModel, window.id)
            return
        }
    }
    val terminalScrollState = rememberLazyListState()
    val terminalScrollScope = rememberCoroutineScope()
    var followTerminalOutput by remember(window.id) { mutableStateOf(true) }

    fun dismissKeyboard() {
        keyboardController?.hide()
        focusManager.clearFocus(force = true)
    }

    BoxWithConstraints(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
    ) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = ((maxWidth.value - 20f) / (7.4f * fontScale)).toInt().coerceIn(32, 100)
        val rows = ((maxHeight.value - 18f) / (18f * fontScale)).toInt().coerceIn(12, 80)
        LaunchedEffect(window.id, columns, rows) {
            delay(CODEX_RESIZE_DEBOUNCE_MILLIS)
            viewModel.resizeCodexTerminal(columns, rows)
        }
        val fallback = when (status) {
            TerminalStatus.Connecting -> "正在连接 ${window.title}…"
            TerminalStatus.Connected -> "${window.cliLabel} 已连接，等待终端输出…"
            TerminalStatus.Disconnected -> "${window.cliLabel} 窗口连接已结束"
            is TerminalStatus.Error -> status.message
        }
        val terminalText = viewModel.codexTerminalText.ifBlank { fallback }
        val terminalLines = remember(terminalText) { terminalText.split('\n') }
        LaunchedEffect(window.id, terminalScrollState) {
            snapshotFlow {
                val layout = terminalScrollState.layoutInfo
                val lastVisible = layout.visibleItemsInfo.lastOrNull()
                val atBottom = lastVisible != null &&
                    lastVisible.index == layout.totalItemsCount - 1 &&
                    lastVisible.offset + lastVisible.size <=
                    layout.viewportEndOffset + CODEX_SCROLL_BOTTOM_THRESHOLD_PX
                terminalScrollState.isScrollInProgress to atBottom
            }.collectLatest { (scrolling, atBottom) ->
                if (scrolling) {
                    followTerminalOutput = atBottom
                }
            }
        }
        LaunchedEffect(
            window.id,
            terminalLines.size,
            followTerminalOutput,
        ) {
            if (followTerminalOutput && terminalLines.isNotEmpty()) {
                terminalScrollState.scrollToItem(terminalLines.lastIndex)
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 9.dp, vertical = 8.dp),
            state = terminalScrollState,
        ) {
            itemsIndexed(terminalLines) { _, line ->
                Text(
                    line,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 18.dp),
                    color = if (status is TerminalStatus.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    softWrap = false,
                    maxLines = 1,
                )
            }
        }
        if (!followTerminalOutput && terminalLines.size > 1) {
            FilledTonalButton(
                onClick = {
                    followTerminalOutput = true
                    terminalScrollScope.launch {
                        terminalScrollState.scrollToItem(terminalLines.lastIndex)
                    }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
            ) { Text("回到底部") }
        }
        if (!connected && status !is TerminalStatus.Connecting) {
            FilledTonalButton(
                onClick = viewModel::reconnectCodexWindow,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) { Text("重连") }
        }
    }

    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 6.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (window.mode == "codex") {
                    CodexKeyButton("Shift+←", connected) { viewModel.sendCodexKey(CODEX_SHIFT_LEFT) }
                    CodexKeyButton("1", connected) { viewModel.sendCodexKey("1") }
                    CodexKeyButton("2", connected) { viewModel.sendCodexKey("2") }
                    CodexKeyButton("3", connected) { viewModel.sendCodexKey("3") }
                    CodexKeyButton("/permissions", connected) {
                        dismissKeyboard()
                        viewModel.sendCodexPrompt("/permissions")
                    }
                    CodexKeyButton("/model", connected) {
                        dismissKeyboard()
                        viewModel.sendCodexPrompt("/model")
                    }
                }
                CodexKeyButton("Esc", connected) { viewModel.sendCodexKey("\u001b") }
                CodexKeyButton("Tab", connected) { viewModel.sendCodexKey("\t") }
                CodexKeyButton("回车", connected) { viewModel.sendCodexKey("\r") }
                CodexKeyButton("↑", connected) { viewModel.sendCodexKey("\u001b[A") }
                CodexKeyButton("↓", connected) { viewModel.sendCodexKey("\u001b[B") }
                CodexKeyButton("←", connected) { viewModel.sendCodexKey("\u001b[D") }
                CodexKeyButton("→", connected) { viewModel.sendCodexKey("\u001b[C") }
                CodexKeyButton("^C", connected) { viewModel.sendCodexControl(3) }
                CodexKeyButton("^D", connected) { viewModel.sendCodexControl(4) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        viewModel.updateCodexDraft(window.id, it.text)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = TERMINAL_INPUT_MIN_HEIGHT_DP.dp, max = 132.dp),
                    enabled = connected && !viewModel.codexPromptSending,
                    placeholder = { Text("给 Codex 发消息", fontSize = 15.sp) },
                    minLines = 1,
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    textStyle = MaterialTheme.typography.bodyLarge,
                    shape = RoundedCornerShape(23.dp),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
                Spacer(Modifier.width(7.dp))
                val sendEnabled = connected && !viewModel.codexPromptSending && input.text.isNotBlank() && input.composition == null
                IconButton(
                    onClick = {
                        val submitted = input.text
                        dismissKeyboard()
                        viewModel.sendCodexPrompt(submitted) {
                            viewModel.updateCodexDraft(window.id, "")
                            input = TextFieldValue("")
                        }
                    },
                    enabled = sendEnabled,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(if (sendEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Canvas(Modifier.size(23.dp).semantics { contentDescription = "发送给 Codex" }) {
                        val ink = if (sendEnabled) Color.White else Color.Gray
                        val d = size.width
                        val top = androidx.compose.ui.geometry.Offset(.5f*d,.16f*d)
                        for ((x,y) in listOf(.5f to .86f, .21f to .46f, .79f to .46f)) {
                            drawLine(ink,top,androidx.compose.ui.geometry.Offset(x*d,y*d),2.4.dp.toPx(),androidx.compose.ui.graphics.StrokeCap.Round)
                        }
                    }
                }
            }
            if (input.composition != null || !connected) Text(
                when {
                    input.composition != null -> "请先确认输入法候选词，再发送"
                    status is TerminalStatus.Connecting -> "正在恢复服务器终端…"
                    status is TerminalStatus.Error -> status.message
                    else -> "窗口暂未连接"
                },
                modifier = Modifier.padding(start = 4.dp, top = 3.dp),
                color = if (input.composition != null || status is TerminalStatus.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CodexKeyButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.widthIn(min = if (label.length > 5) 72.dp else 49.dp),
        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp),
    ) {
        Text(label, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1)
    }
}

internal const val CODEX_SHIFT_LEFT = "\u001b[1;2D"
private const val CODEX_RESIZE_DEBOUNCE_MILLIS = 180L
private const val CODEX_SCROLL_BOTTOM_THRESHOLD_PX = 24


internal fun formatCliSessionTime(value: String): String = runCatching {
    java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}.getOrDefault(value.replace("T", " ").take(16))
