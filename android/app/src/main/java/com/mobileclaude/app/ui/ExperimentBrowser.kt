package com.mobileclaude.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobileclaude.app.AppViewModel
import com.mobileclaude.app.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

@Composable
internal fun RemoteFilesScreen(vm: AppViewModel, charts: Boolean) {
    if (vm.labFiles) {
        LabFileBrowser(vm, charts)
        return
    }
    val profile = vm.activeProfile?.id
    val run = vm.labRun
    val root = vm.labRoot
    val view = when {
        run?.planned == true -> "report"
        charts -> "curves"
        else -> "results"
    }
    val indexKey = "$profile\u0000${root.orEmpty()}"
    val detailKey = "$profile\u0000${run?.path}\u0000$view"
    var refresh by remember(indexKey, detailKey) { mutableIntStateOf(0) }
    var index by remember(indexKey) { mutableStateOf(vm.labIndices.peek(indexKey)) }
    var detail by remember(detailKey) { mutableStateOf(vm.labDetails.peek(detailKey)) }
    var busy by remember(indexKey,detailKey) { mutableStateOf(false) }
    var error by remember(indexKey,detailKey) { mutableStateOf<String?>(null) }
    val online = vm.connectionStatus is ConnectionStatus.Connected
    val c = MaterialTheme.colorScheme
    fun back() {
        if (run != null) vm.openLab(null)
        else { vm.labRoot = null; vm.labProject = "" }
    }
    BackHandler(run != null || root != null) { back() }
    LaunchedEffect(indexKey,detailKey,refresh,online) {
        if (!online) return@LaunchedEffect
        val fresh = if (run == null) vm.labIndices.fresh(indexKey) && index?.pending == false
                    else vm.labDetails.fresh(detailKey)
        if (refresh == 0 && fresh) return@LaunchedEffect
        busy = true
        error = null
        try {
            if (run == null) {
                var attempt = 0
                do {
                    if (attempt > 0) delay((400L * attempt).coerceAtMost(2000L))
                    val snapshot = vm.experiments(root, refresh > 0 && attempt == 0)
                    vm.labIndices.put(indexKey, snapshot)
                    index = snapshot
                    attempt++
                } while (snapshot.pending && attempt < 25)
                if (index?.pending == true) error = "部分目录响应较慢，稍后可刷新。"
            } else {
                val updated = vm.experiment(run.path, view)
                vm.labDetails.put(detailKey, updated)
                detail = updated
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "无法读取实验记录"
        } finally { busy = false }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (charts) "训练曲线" else "实验结果", run?.project ?: vm.activeProfile?.name) {
            if (run != null || root != null) IconButton({ back() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack,"返回实验列表", tint = c.primary)
            }
            TextButton({
                vm.labFiles = true
                if (run != null) vm.browseRemoteFiles(run.path)
            }) { Text("文件") }
            IconButton({ refresh++ }, enabled = !busy) { Icon(Icons.Default.Refresh, "刷新实验", tint = c.primary) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!online || error != null) Text(if (!online) "正在等待服务器连接…" else error.orEmpty(),
            color = c.error, modifier = Modifier.padding(16.dp))
        if (run == null) {
            index?.let { RunList(vm,it,charts) }
        } else {
            detail?.let { RunDetail(vm,run,it,charts) }
        }
    }
}

@Composable
private fun Panel(body: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(),shape = RoundedCornerShape(20.dp),color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp),content = body)
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Choices(items: List<String>, selected: String, choose: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val state = rememberLazyListState()
    LaunchedEffect(selected, items) {
        val index = items.indexOf(selected)
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            state.scrollToItem(index)
        }
    }
    LazyRow(state = state,horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        items(items) { label ->
            val active = label == selected
            Surface(onClick = { choose(label) },shape = RoundedCornerShape(18.dp),
                color = if (active) c.primary else c.surfaceVariant) {
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    color = if (active) c.onPrimary else c.onSurface,
                    modifier = Modifier.padding(horizontal = 13.dp,vertical = 9.dp))
            }
        }
    }
}

@Composable
private fun RunList(vm: AppViewModel, index: LabIndex, charts: Boolean) {
    val projects = index.runs.map { it.project }.distinct().sorted()
    val selected = vm.labProject.takeIf { it in projects } ?: "全部"
    var query by rememberSaveable(vm.labRoot) { mutableStateOf("") }
    val visible = index.runs.filter { (selected == "全部" || it.project == selected) &&
        (it.name + " " + it.title + " " + it.project).contains(query.trim(),true) }
    val c = MaterialTheme.colorScheme
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp,bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)) {
        item { SearchBarField(query, "搜索任务、运行名或种子") { query = it } }
        if (projects.isNotEmpty()) item { Choices(listOf("全部")+projects,selected) { vm.labProject = if (it=="全部") "" else it } }
        if (vm.labRoot != null) item { Caption(vm.labRoot.orEmpty()) }
        if (index.note.isNotBlank()) item { Caption(index.note) }
        if (visible.isEmpty() && !index.pending) item {
            Panel {
                Text(if (query.isNotBlank()) "没有匹配的实验" else "选择实验目录",fontWeight = FontWeight.SemiBold)
                Caption("在“文件”中打开运行目录或它的上级目录，点“识别当前目录中的实验”。也可以直接浏览日志与视频。")
                TextButton({ vm.labFiles = true }) { Text("浏览文件") }
            }
        }
        visible.groupBy { it.project }.forEach { (project, all) ->
            val runs = all.sortedBy { it.check }
            item { Text(project + "  ·  " + runs.size, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
            items(runs, key = { it.path }) { run ->
                val color = if (charts) c.primary else if (run.video) WarmOrange else c.primary
                Surface({ vm.openLab(run) }, shape = RoundedCornerShape(18.dp), color = c.surface) {
                    Row(Modifier.padding(15.dp),verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).background(color.copy(alpha = .12f),RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center) {
                            LabIcon(if (charts) MainTab.CURVES else MainTab.FILES,color,Modifier.size(25.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text((if (run.check) "检查 · " else "") + run.title,
                                fontWeight = FontWeight.SemiBold,maxLines = 2,overflow = TextOverflow.Ellipsis)
                            if (run.title != run.name) Caption(run.name)
                            Caption(listOfNotNull(run.source.ifBlank { null }, if (run.video) "策略视频" else null,
                                if (run.text) "文本样本" else null, if (run.report && !run.planned) "实验前报告" else null,
                                formatCliSessionTime(run.modifiedAt)).joinToString(" · "))
                        }
                        CopyNameButton(run.copyNames())
                    }
                }
            }
        }
    }
}

@Composable
private fun RunDetail(vm: AppViewModel, run: LabRun, data: LabDetail, charts: Boolean) {
    val uri = LocalUriHandler.current
    val clips = data.clips
    val samples = data.samples
    var video by remember(run) { mutableStateOf(clips.isNotEmpty()) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var expanded by rememberSaveable(run.path) { mutableStateOf(run.planned) }
    LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp,end = 16.dp,bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(run.title, fontWeight = FontWeight.Bold,fontSize = 20.sp)
                    Caption(listOf(run.source,run.name).filter { it.isNotBlank() }.joinToString(" · "))
                }
                CopyNameButton(run.copyNames())
                if (data.wandb.isNotBlank()) TextButton({
                    runCatching { uri.openUri(data.wandb) }.onFailure { vm.showError("无法打开 W&B 链接") }
                }) { Text("W&B ↗") }
            }
        }
        val report = data.report
        if (report != null) item {
            PlanCard(report, expanded, run.planned, data.curves.metrics,
                toggle = { expanded = !expanded },
                select = { name ->
                    expanded = false
                    vm.labMetric = name
                    scope.launch { list.scrollToItem(0) }
                })
        } else item { Caption("本次运行未记录实验前报告") }
        if (run.planned) {
            item { Caption("此处仅展示实验计划。运行开始后，返回列表刷新即可查看已记录的曲线和结果。") }
            return@LazyColumn
        }
        item {
            Caption(when (data.source) {
                "wandb" -> "W&B 运行记录 · 本地读取"
                "projection" -> if (data.wandb.isBlank()) "统一指标 · metrics.jsonl" else "W&B 同步指标 · metrics.jsonl"
                else -> "本地指标日志"
            })
        }
        if (data.curves.note.isNotBlank()) item { Caption(data.curves.note) }
        if (charts) {
            chartItems(vm, data) { scope.launch { list.animateScrollToItem(0) } }
        } else {
            if (clips.isNotEmpty() && samples.isNotEmpty()) item {
                Choices(listOf("视频","文本样本"),if (video) "视频" else "文本样本") { video = it == "视频" }
            }
            when {
                clips.isNotEmpty() && (video || samples.isEmpty()) -> item { VideoResults(vm,clips) }
                samples.isNotEmpty() -> item { TextResults(vm,samples) }
                else -> item { Panel { Caption("本次运行还没有可展示的视频或文本样本。") } }
            }
            if (data.hasCurves) item {
                TextButton({ vm.selectTab(MainTab.CURVES) }) { Text("查看本次训练曲线 →") }
            }
        }
    }
}

@Composable
private fun PlanCard(plan: Preflight, expanded: Boolean, planned: Boolean, metrics: List<Metric>,
                     toggle: () -> Unit, select: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Panel {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "切换报告详情", onClick = toggle)
            .heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("实验前报告", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(if (expanded) "收起  ⌃" else "展开  ⌄", color = c.primary, fontSize = 14.sp)
        }
        if (expanded) Caption("实验目标")
        Text(plan.objective, lineHeight = 22.sp, fontSize = 15.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
        Text("预计耗时  ·  " + plan.duration.ifBlank { "未提供" }, color = c.primary, fontSize = 14.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
        if (expanded) {
            for ((label, value) in listOf("实验方案" to plan.method, "数据集" to plan.dataset,
                    "实验环境" to plan.environment, "计算资源" to plan.resources)) {
                if (value.isNotBlank()) PlanField(label, value)
            }
            if (plan.metrics.isNotEmpty()) {
                HorizontalDivider(color = c.outline.copy(alpha = .25f))
                Caption("实验指标")
                for ((name, description) in plan.metrics) {
                    val metric = metrics.find { it.name == name }
                    if (!planned && metric != null) {
                        TextButton(onClick = { select(name) }, contentPadding = PaddingValues(0.dp)) {
                            Text("$name  ·  查看曲线 →")
                        }
                    } else Text(name, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                    Text(description, fontSize = 14.sp, lineHeight = 21.sp)
                }
            }
            if (plan.evaluation.isNotBlank()) PlanField("评估与成功标准", plan.evaluation)
            if (plan.notes.isNotBlank()) PlanField("补充说明", plan.notes)
        }
    }
}

@Composable
private fun PlanField(label: String, value: String) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .25f))
    Caption(label)
    Text(value, fontSize = 15.sp, lineHeight = 22.sp)
}

private fun LazyListScope.chartItems(vm: AppViewModel, data: LabDetail, scrollUp: () -> Unit) {
    val all = data.curves.metrics
    val metric = all.firstOrNull { it.name == vm.labMetric } ?: all.firstOrNull()
    if (metric == null) {
        item { Caption("暂无标量记录。可在文件中直接打开其他指标日志。") }
        return
    }
    item {
        Panel {
            Text(metric.name, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            key(metric.name) { MetricChart(metric,vm.labStep) { vm.labStep = it } }
            val steps = data.clips.map { it.step } + data.samples.map { it.step }
            val target = vm.labStep ?: metric.points.last().x.toLong()
            val nearest = nearestStep(steps, target)
            if (nearest != null || data.hasText) TextButton({
                vm.labStep = target
                vm.selectTab(MainTab.FILES)
            }) { Text(if (data.hasText) "查看最近的评估结果 →" else "查看最近的评估结果 · Step $nearest →") }
        }
    }
    item { MetricGrid(vm, all, metric, scrollUp) }
}

@Composable
private fun MetricGrid(vm: AppViewModel, all: List<Metric>, selected: Metric, scrollUp: () -> Unit) {
    val c = MaterialTheme.colorScheme
    fun group(m: Metric) = when (m.name.substringBefore('/')) {
        "train", "loss" -> "训练"
        "eval" -> "评估"
        "progress", "memory", "speed", "time" -> "资源与进度"
        else -> "其他"
    }
    var section by remember { mutableStateOf("常用") }
    val labels = listOf("常用") + all.map { group(it) }.distinct()
    val metrics = if (section == "常用") all.take(6) else all.filter { group(it) == section }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Choices(labels,section) { section = it }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = metricColumns(maxWidth.value, androidx.compose.ui.platform.LocalDensity.current.fontScale)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (row in metrics.chunked(columns)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (m in row) {
                            val active = m.name == selected.name
                            val ink = if (group(m) == "评估") androidx.compose.ui.graphics.Color(0xFF159B77) else c.primary
                            Surface(onClick = { vm.labMetric = m.name; scrollUp() },
                                modifier = Modifier.weight(1f), color = c.surface,
                                shape = RoundedCornerShape(16.dp),
                                border = if (active) BorderStroke(1.dp,c.primary) else null) {
                                Column(Modifier.padding(12.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(m.name,fontSize = 12.sp, lineHeight = 16.sp,maxLines = 3,overflow = TextOverflow.Ellipsis)
                                    Text(m.points.last().y.label(),fontWeight = FontWeight.Bold,fontSize = 17.sp)
                                    val points = m.points
                                    val lo = points.minOf { it.y }
                                    val hi = points.maxOf { it.y }
                                    Canvas(Modifier.fillMaxWidth().height(43.dp)) {
                                        val path = Path()
                                        for ((i,p) in points.withIndex()) {
                                            val x = size.width * ratioOf(p.x,points.first().x,points.last().x)
                                            val y = size.height * (1f-ratioOf(p.y,lo,hi))
                                            if (i == 0) path.moveTo(x,y) else path.lineTo(x,y)
                                            if (i == points.lastIndex) drawCircle(ink,3.dp.toPx(),Offset(x,y))
                                        }
                                        drawPath(path,ink,style = Stroke(1.7.dp.toPx()))
                                    }
                                }
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stats(values: Map<String,String>) {
    val c = MaterialTheme.colorScheme
    val labels = mapOf("correct" to "答对", "tokens" to "Token 数", "reward" to "奖励",
        "fell" to "跌倒", "finished" to "完成", "duration_s" to "时长 (s)", "frames" to "帧数",
        "completion_fraction" to "完成比例","root_travel_m" to "移动距离 (m)",
        "joint_rmse_rad" to "关节 RMSE (rad)", "root_rmse_m" to "根节点 RMSE (m)",
        "truncated" to "截断", "hit" to "命中", "format" to "格式正确")
    for ((key,value) in values) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(labels[key] ?: key,Modifier.weight(1f),fontSize = 13.sp,color = c.onSurfaceVariant)
            Text(when (value) { "true" -> "是"; "false" -> "否"; else -> value.toDoubleOrNull()?.label() ?: value },
                fontSize = 14.sp,fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun VideoResults(vm: AppViewModel, clips: List<RunClip>) {
    val steps = clips.map { it.step }.distinct().sortedDescending()
    val step = nearestStep(steps,vm.labStep) ?: return
    val group = clips.filter { it.step == step }
    var number by remember(step) { mutableIntStateOf(0) }
    val clip = group.getOrElse(number) { group.first() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Caption("策略回放 · 共 ${clips.size} 段 · Step $step")
        Choices(steps.map { it.toString() }, step.toString()) { vm.labStep = it.toLong() }
        if (group.size > 1) Choices(group.indices.map { "片段 " + (it+1) },"片段 " + (number+1)) {
            number = it.substringAfter(" ").toInt()-1
        }
        val url = vm.remoteFileContentUrl(clip.path)
        if (url != null) key(url) { VideoPlayerCard(url,"Step $step  ·  " + clip.title) }
        else Caption("等待视频连接…")
        if (clip.stats.isNotEmpty()) Panel {
            Text("本次评估", fontWeight = FontWeight.SemiBold)
            Stats(clip.stats)
        }
    }
}

@Composable
private fun TextResults(vm: AppViewModel, samples: List<Rollout>) {
    val steps = samples.map { it.step }.distinct().sortedDescending()
    val step = nearestStep(steps,vm.labStep) ?: return
    val current = samples.filter { it.step == step }
    val chosen = current.firstOrNull { it.id == vm.labSample } ?: current.first()
    val versions = matchingRollouts(samples,chosen)
    var compare by remember(chosen.id) { mutableStateOf(false) }
    var find by remember(step) { mutableStateOf("") }
    val matches = if (find.isBlank()) current else current.filter {
        it.prompt.contains(find,true) || it.id.contains(find,true) || it.kind.contains(find,true)
    }
    val position = matches.indexOf(chosen)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Caption("推理样本 · Step $step · 本步 ${current.size} 条")
        Choices(steps.map { it.toString() },step.toString()) {
            val target = it.toLong()
            vm.labSample = chosen.id
            vm.labStep = target
            find = ""
        }
        if (current.size > 6) SearchBarField(find,"按题目、类型或 ID 搜索") { query ->
            find = query
            current.firstOrNull { it.prompt.contains(query,true) || it.id.contains(query,true) ||
                it.kind.contains(query,true) }?.let { vm.labSample = it.id }
        }
        if (vm.labSample.isNotBlank() && chosen.id != vm.labSample && find.isBlank()) {
            Caption("该步未记录上一条样本，已显示本步首条。")
        }
        if (position < 0) {
            Caption("没有匹配的样本")
            return@Column
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.labSample = matches[position-1].id }, enabled = position > 0) { Text("上一条") }
            Text("${position+1} / ${matches.size}",fontWeight = FontWeight.SemiBold)
            TextButton({ vm.labSample = matches[position+1].id },enabled = position < matches.lastIndex) { Text("下一条") }
        }
        Panel {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Caption("题目" + chosen.kind.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
                }
                TranslateQuestion(chosen.prompt)
            }
            ReadingText(chosen.prompt,font = 16)
            if (chosen.reference.isNotBlank()) {
                HorizontalDivider()
                Caption("参考答案")
                ReadingText(chosen.reference,font = 14)
            }
        }
        val baseline = versions.firstOrNull { it.step < step }
        if (baseline != null) TextButton({ compare = !compare }) {
            Text(if (compare) "收起对照" else "与同题 Step ${baseline.step} 对照")
        }
        for (row in listOfNotNull(baseline?.takeIf { compare }, chosen)) {
            key(row.step,row.id) {
                Panel {
                    Text("模型回答 · Step ${row.step}",color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold)
                    ReadingText(row.response.ifBlank { "（空回答）" })
                    if (row.scores.isNotEmpty()) Stats(row.scores)
                    if (row.evidence.isNotBlank()) {
                        var expanded by remember(row) { mutableStateOf(false) }
                        TextButton({ expanded = !expanded }) { Text(if (expanded) "收起证据" else "查看证据与工具输出") }
                        if (expanded) ReadingText(row.evidence,font = 13)
                    }
                }
            }
        }
    }
}
