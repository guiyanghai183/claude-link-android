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

private enum class ResultType(val label: String) {
    ALL("全部"), VIDEO("视频"), CURVE("曲线"), IMAGE("图片")
}

@Composable
internal fun LabFileBrowser(vm: AppViewModel, charts: Boolean) {
    val listing = vm.remoteFileListing
    val c = MaterialTheme.colorScheme
    val profile = vm.activeProfile?.id
    var filter by rememberSaveable(profile, charts) { mutableStateOf(ResultType.ALL) }
    var editing by remember(profile, listing?.path) { mutableStateOf(false) }
    var path by remember(profile, listing?.path) { mutableStateOf(listing?.path.orEmpty()) }
    var query by rememberSaveable(profile, listing?.path, charts) { mutableStateOf("") }
    LaunchedEffect(profile, vm.connectionStatus is ConnectionStatus.Connected) {
        if (vm.connectionStatus is ConnectionStatus.Connected) vm.loadResultDirectory()
    }
    val groups = remember(listing,filter,query,charts) {
        listing?.entries.orEmpty().filter {
            it.name.contains(query.trim(), true) && when {
                it.isDirectory -> true
                charts -> it.isCurveFile() || it.isImageFile()
                filter == ResultType.CURVE -> it.isCurveFile()
                filter == ResultType.VIDEO -> it.isVideoFile()
                filter == ResultType.IMAGE -> it.isImageFile()
                else -> true
            }
        }.sortedByDescending { it.modifiedAt }.groupBy {
            when {
                it.isDirectory -> "文件夹"
                it.isCurveFile() -> "指标日志"
                it.isImageFile() -> "图片"
                it.isVideoFile() -> "视频"
                else -> "其他文件"
            }
        }
    }
    BackHandler(enabled = listing?.parent != null && vm.remoteFilePreview == null) {
        if (query.isNotEmpty()) query = "" else vm.browseRemoteFiles(listing?.parent)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader(if (charts) "训练曲线" else "实验结果", vm.activeProfile?.name) {
            TextButton({ vm.labFiles = false }) { Text("实验") }
            listing?.parent?.let { parent ->
                IconButton({ vm.browseRemoteFiles(parent) }, enabled = !vm.remoteFilesBusy) {
                    Icon(Icons.Default.ArrowBack,"上级目录",tint = c.primary)
                }
            }
            IconButton(vm::refreshRemoteFiles, enabled = !vm.remoteFilesBusy) {
                Icon(Icons.Default.Refresh,"刷新目录",tint = c.primary)
            }
        }
        if (vm.remoteFilesBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (listing == null) {
            if (!vm.remoteFilesBusy) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                TextButton(vm::refreshRemoteFiles) { Text("重新加载目录") }
            }
            return@Column
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(onClick = { editing = !editing }, shape = RoundedCornerShape(14.dp), color = c.surface) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Home,"切换目录", tint = c.primary, modifier = Modifier.size(20.dp))
                    Text(listing.path, modifier = Modifier.weight(1f).padding(horizontal = 9.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                    Text("更改", color = c.primary, fontSize = 14.sp)
                }
            }
            if (!charts) {
                Row(Modifier.background(c.surfaceVariant,RoundedCornerShape(12.dp)).padding(3.dp)) {
                    ResultType.entries.forEach { kind ->
                        val active = filter == kind
                        Surface(onClick = { filter = kind }, modifier = Modifier.weight(1f).semantics { selected = active },
                            shape = RoundedCornerShape(10.dp), shadowElevation = if (active) 1.dp else 0.dp,
                            color = if (active) c.surface else Color.Transparent) {
                            Box(Modifier.heightIn(min = 34.dp),contentAlignment = Alignment.Center) {
                                Text(kind.label,fontSize = 14.sp,fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
        key(listing.path,filter) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 30.dp)) {
                item {
                    Spacer(Modifier.height(10.dp))
                    SearchBarField(query,"搜索当前目录") { query = it }
                    TextButton({
                        vm.labRoot = listing.path
                        vm.labProject = ""
                        vm.openLab(null)
                        vm.labFiles = false
                    }) { Text("识别当前目录中的实验 →") }
                }
                if (groups.keys.none { it != "文件夹" }) item {
                    Text(when {
                        query.isNotEmpty() -> "当前目录没有匹配的文件"
                        charts -> "进入实验目录，选择 CSV、TSV、JSON、JSONL、LOG 或 TensorBoard 事件文件。"
                        else -> "当前目录没有匹配的结果，可进入子目录查看。"
                    },Modifier.padding(horizontal = 6.dp,vertical = 12.dp),color = c.onSurfaceVariant,fontSize = 13.sp)
                }
                val order = if (charts) listOf("指标日志","图片","文件夹")
                    else listOf("视频","指标日志","图片","文件夹","其他文件")
                order.forEach { group ->
                    val entries = groups[group] ?: return@forEach
                    item { Text(group + "  ·  " + entries.size, Modifier.padding(start = 8.dp,top = 16.dp,bottom = 7.dp),
                        fontSize = 13.sp, color = c.onSurfaceVariant) }
                    itemsIndexed(entries,key = { _,e -> e.name }) { i,e ->
                        GroupRow(i, entries.size, !vm.remoteFilesBusy, { if (e.isDirectory) query = ""; vm.openRemoteFile(e) }) {
                            val color = when {
                                e.isDirectory -> c.primary
                                e.isVideoFile() -> Color(0xFFE74464)
                                e.isCurveFile() -> Color(0xFF159B77)
                                else -> Color(0xFF8570E5)
                            }
                            Box(Modifier.size(37.dp).background(color.copy(alpha = .13f),RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center) {
                                when {
                                    e.isDirectory -> Icon(Icons.Default.Home,null,Modifier.size(20.dp), tint = color)
                                    e.isCurveFile() -> LabIcon(MainTab.CURVES,color,Modifier.size(22.dp))
                                    e.isVideoFile() -> LabIcon(MainTab.FILES,color,Modifier.size(22.dp))
                                    else -> Text(e.name.substringAfterLast('.', "–").uppercase().take(4),fontSize = 11.sp,
                                        color = color,fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name,fontWeight = FontWeight.Medium,fontSize = 16.sp,maxLines = 2,overflow = TextOverflow.Ellipsis)
                                Text((if (e.isDirectory) "" else e.size.remoteFileSize() + "  ·  ") + formatCliSessionTime(e.modifiedAt),
                                    fontSize = 12.sp,color = c.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    if (editing && listing != null) {
        fun go(target: String) {
            if (target.isBlank()) return
            editing = false
            query = ""
            vm.browseRemoteFiles(target.trim())
        }
        AlertDialog(onDismissRequest = { editing = false; vm.clearRemotePathSuggestions() },
            title = { Text("实验目录") },text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ServerAbsolutePathInput(path, { path = it; vm.suggestRemotePath(it) },
                        vm.remotePathSuggestions,{ go(path) },{ go(it.path) })
                    vm.activeCodexWindow?.projectPath?.let { project ->
                        TextButton({ go(project) }) { Text("当前 Codex 目录  ·  " + project) }
                    }
                    listing.locations.forEach { loc -> TextButton({ go(loc.path) }) { Text(loc.name + "  ·  " + loc.path) } }
                }
            }, confirmButton = { TextButton({ editing = false; vm.clearRemotePathSuggestions() }) { Text("取消") } })
    }
}

@Composable
internal fun ZoomablePlot(bitmap: android.graphics.Bitmap, name: String) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
        .pointerInput(bitmap) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; offset = Offset.Zero }) }
        .pointerInput(bitmap) {
            detectTransformGestures { _,pan,zoom,_ ->
                scale = (scale*zoom).coerceIn(1f,6f)
                val x = size.width*(scale-1)/2
                val y = size.height*(scale-1)/2
                offset = Offset((offset.x+pan.x).coerceIn(-x,x),(offset.y+pan.y).coerceIn(-y,y))
            }
        }) {
        Image(bitmap.asImageBitmap(),name,Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
        })
    }
}
