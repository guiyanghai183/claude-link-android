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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobileclaude.app.AppViewModel
import com.mobileclaude.app.data.*

import kotlinx.coroutines.CancellationException
import java.util.Locale
import kotlin.math.abs

internal fun Double.label(): String = when {
    this == 0.0 -> "0"
    abs(this) < 0.0001 || abs(this) >= 1e9 -> String.format(Locale.US, "%.4e",this)
    else -> java.math.BigDecimal.valueOf(this).round(java.math.MathContext(7)).stripTrailingZeros().toPlainString()
}

@Composable
internal fun CurveViewer(vm: AppViewModel, entry: RemoteFileEntry) {
    var epoch by remember { mutableIntStateOf(0) }
    var data by remember(entry.path) { mutableStateOf<Curves?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var name by rememberSaveable(entry.path) { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    LaunchedEffect(entry.path, epoch) {
        loading = true
        failure = null
        try {
            data = vm.curves(entry.path)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            failure = e.message ?: "暂时无法读取指标"
        } finally { loading = false }
    }
    val metrics = data?.metrics.orEmpty()
    val metric = metrics.firstOrNull { it.name == name } ?: metrics.firstOrNull()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Surface({ expanded = true },enabled = metrics.isNotEmpty(),shape = RoundedCornerShape(12.dp),
                    color = c.primary.copy(alpha = .09f)) {
                    Row(Modifier.padding(horizontal = 13.dp,vertical = 10.dp),verticalAlignment = Alignment.CenterVertically) {
                        Text(metric?.name ?: "选择指标", color = c.primary, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ArrowDropDown,"切换指标",tint = c.primary)
                    }
                }
                DropdownMenu(expanded, { expanded = false }, Modifier.heightIn(max = 340.dp)) {
                    metrics.forEach { m ->
                        DropdownMenuItem(text = { Text(m.name, color = if (m == metric) c.primary else c.onSurface) },
                            onClick = { name = m.name; expanded = false })
                    }
                }
            }
            IconButton({ epoch++ },enabled = !loading) {
                if (loading) CircularProgressIndicator(Modifier.size(19.dp),strokeWidth = 2.dp)
                else Icon(Icons.Default.Refresh,"刷新曲线",tint = c.primary)
            }
        }
        failure?.let { Text((if (metric != null) "刷新失败，保留上次数据。 " else "") + it, color = c.error) }
        if (metric == null && failure == null && !loading)
            Text("没有找到数值指标。请检查日志格式，或切换到原文。", color = c.onSurfaceVariant)
        if (metric != null) key(metric) { MetricChart(metric) }
        data?.note?.takeIf { it.isNotBlank() }?.let { Text(it, color = c.onSurfaceVariant, fontSize = 12.sp) }
    }
}

@Composable
internal fun MetricChart(metric: Metric, step: Long? = null, onPick: (Long) -> Unit = {}) {
    val points = metric.points
    val colors = MaterialTheme.colorScheme
    val all = remember(points) { ChartScale(points,points.indices) }
    val state = rememberSaveable(metric.name,points.size,saver = ChartControl.saver(points.size)) {
        ChartControl(points.size,if (step == null) points.lastIndex else points.indices.minBy { abs(points[it].x-step) })
    }
    val sample = points[state.chosen]
    var full by rememberSaveable(metric.name) { mutableStateOf(false) }
    val latest by rememberUpdatedState(onPick)
    fun choose(index: Int) {
        state.chosen = index
        latest(points[index].x.toLong())
    }
    fun move(anchor: Int, zoom: Float, pan: Float) {
        state.window = state.window.move(points.size,anchor,zoom,pan)
        if (state.chosen !in state.window.range) choose(state.chosen.coerceIn(state.window.range))
    }
    val scale = remember(points,state.window.range) { ChartScale(points,state.window.range) }
    val picked = state.chosen
    val label = if (picked == points.lastIndex) "最新值" else "选中值"
    val axis = metric.axis + "  " + sample.x.label()

    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = colors.onSurfaceVariant,fontSize = 12.sp)
            Text(sample.y.label(),fontWeight = FontWeight.Bold,fontSize = 26.sp,lineHeight = 32.sp)
            Text(axis,color = colors.primary,fontSize = 13.sp)
        }
        TextButton({ full = true }) { Text("全屏") }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val height = (maxWidth * .68f).coerceIn(185.dp,295.dp)
        ChartPlot(metric,scale,picked,Modifier.fillMaxWidth().height(height),::choose,::move)
    }
    if (state.window.range != points.indices) {
        TextButton({ state.reset() }) { Text("恢复全程 · 当前 ${scale.range.count()} 个点") }
    }
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth.value / fontScale < 282f
        val stats = listOf("最新" to points.last().y, "最低" to all.low, "最高" to all.high)
        if (narrow) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((key,value) in stats) Row(Modifier.fillMaxWidth()) {
                Text(key,color = colors.onSurfaceVariant,fontSize = 13.sp,modifier = Modifier.weight(.38f))
                Text(value.label(),fontSize = 14.sp,fontWeight = FontWeight.SemiBold,modifier = Modifier.weight(.62f))
            }
        } else Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((key,value) in stats) Column(Modifier.weight(1f)) {
                Text(key,color = colors.onSurfaceVariant,fontSize = 12.sp)
                Text(value.label(),fontSize = 14.sp,fontWeight = FontWeight.SemiBold)
            }
        }
    }
    val count = if (metric.count > points.size) " · 取样 ${points.size} 点" else ""
    Text("共 ${metric.count} 条$count · 单指读数，双指缩放或平移",
        color = colors.onSurfaceVariant,fontSize = 12.sp,lineHeight = 17.sp)
    if (full) Dialog(onDismissRequest = { full = false },properties = DialogProperties(
        usePlatformDefaultWidth = false,decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(),color = colors.surface) {
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 14.dp,vertical = 4.dp)) {
                val showHelp = maxWidth <= maxHeight && maxHeight > 460.dp
                Column(Modifier.fillMaxSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(metric.name, modifier = Modifier.weight(1f),maxLines = if (showHelp) 2 else 1,
                            overflow = TextOverflow.Ellipsis,fontSize = 16.sp,fontWeight = FontWeight.SemiBold)
                        TextButton({ full = false }) { Text("完成") }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(sample.y.label(),fontSize = if (showHelp) 26.sp else 20.sp,fontWeight = FontWeight.Bold)
                        Text(axis,color = colors.primary,fontSize = 14.sp)
                    }
                    ChartPlot(metric,scale,picked,Modifier.fillMaxWidth().weight(1f),::choose,::move)
                    if (showHelp) {
                        Text("单指拖动看数值，双指缩放或平移。箭头逐点查看。",fontSize = 12.sp,
                            lineHeight = 17.sp,color = colors.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically) {
                        fun nudge(delta: Int) {
                            val i = (state.chosen+delta).coerceIn(points.indices)
                            if (i !in state.window.range) {
                                state.window = state.window.move(points.size,state.chosen,1f,-delta/state.window.span)
                            }
                            choose(i)
                        }
                        ChartButton("‹","上一个点",picked > 0) { nudge(-1) }
                        ChartButton("›","下一个点",picked < points.lastIndex) { nudge(1) }
                        ChartButton("−","缩小",scale.range != points.indices) { move(picked,.5f,0f) }
                        ChartButton("+","放大",state.window.span > 2f) { move(picked,2f,0f) }
                        TextButton({ state.reset(); choose(points.lastIndex) }) { Text("全程") }
                        Text("${picked + 1} / ${points.size}", color = colors.onSurfaceVariant,fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private class ChartControl(private val count: Int, selected: Int) {
    var chosen by mutableIntStateOf(selected.coerceIn(0,count-1))
    var window by mutableStateOf(ChartSlice(0f,count-1f))
    fun reset() { window = ChartSlice(0f,count-1f) }
    companion object {
        fun saver(count: Int) = androidx.compose.runtime.saveable.listSaver<ChartControl,Number>(
            save = { listOf(it.chosen,it.window.start,it.window.span,it.count) },
            restore = {
                ChartControl(count,it[0].toInt()).apply {
                    if (it[3].toInt() == count) window = ChartSlice(it[1].toFloat(),it[2].toFloat())
                }
            })
    }
}

@Composable
private fun ChartButton(symbol: String, label: String, enabled: Boolean, action: () -> Unit) {
    IconButton(action,enabled = enabled, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        Text(symbol,fontSize = 23.sp,fontWeight = FontWeight.Medium)
    }
}

private fun tickText(v: Double): String {
    if (v == 0.0) return "0"
    if (abs(v) >= 1000000 || abs(v) < .001) return String.format(Locale.US,"%.1e",v)
        .replace("e+0","e").replace("e+","e").replace("e-0","e-")
    return java.math.BigDecimal.valueOf(v).round(java.math.MathContext(4)).stripTrailingZeros().toPlainString()
}

private fun ticks(lo: Double,hi: Double,n: Int): List<Pair<Float,String>> {
    if (lo == hi || n <= 1) return listOf(.5f to tickText(lo/2 + hi/2))
    return (0 until n).map { i ->
        val f = i.toDouble()/(n-1)
        f.toFloat() to tickText(lo*(1-f)+hi*f)
    }.distinctBy { it.second }
}

@Composable
private fun ChartPlot(metric: Metric, scale: ChartScale, picked: Int, modifier: Modifier,
                      pick: (Int) -> Unit, move: (Int,Float,Float) -> Unit) {
    val c = MaterialTheme.colorScheme
    val ink = c.primary
    val style = TextStyle(color = c.onSurfaceVariant,fontSize = 11.sp)
    val measure = rememberTextMeasurer()
    val active by rememberUpdatedState(scale)
    val choose by rememberUpdatedState(pick)
    val transform by rememberUpdatedState(move)
    val point = scale.points[picked]
    val shortY = ticks(scale.low,scale.high,5)
    val gutter = shortY.maxOf { measure.measure(it.second,style).size.width }.toFloat()
    val liveGutter by rememberUpdatedState(gutter)
    Canvas(modifier.semantics {
        contentDescription = metric.name + "，" + metric.axis + " " + point.x.label() + "，数值 " + point.y.label()
    }.pointerInput(metric) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dragging = false
            var multitouch = false
            val gap = 9.dp.toPx()
            fun position(x: Float): Float {
                val left = (liveGutter+gap).coerceAtMost(size.width*.36f)
                return ((x-left)/(size.width-left-gap).coerceAtLeast(1f)).coerceIn(0f,1f)
            }
            do {
                val event = awaitPointerEvent()
                val contacts = event.changes.filter { it.pressed }
                if (contacts.size >= 2) {
                    multitouch = true
                    val center = event.calculateCentroid(useCurrent = false)
                    if (center.x.isFinite()) {
                        val i = active.nearest(position(center.x))
                        transform(i,event.calculateZoom(),event.calculatePan().x/size.width.coerceAtLeast(1))
                    }
                    event.changes.forEach { it.consume() }
                } else if (!multitouch) {
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    val diff = change.position - down.position
                    if (!dragging && diff.getDistance() >= viewConfiguration.touchSlop) {
                        if (abs(diff.y) > abs(diff.x)) break
                        dragging = true
                    }
                    if (dragging || !change.pressed) {
                        choose(active.nearest(position(change.position.x)))
                        change.consume()
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }) {
        val gap = 9.dp.toPx()
        val textHeight = measure.measure("0",style).size.height.toFloat()
        val left = (gutter+gap).coerceAtMost(size.width*.36f)
        val top = maxOf(textHeight/2,gap)
        val w = size.width-left-gap
        val h = size.height-top-textHeight-2*gap
        if (w <= 0f || h <= 0f) return@Canvas
        val yLabels = ticks(scale.low,scale.high,axisSlots(h+textHeight,textHeight+gap))
        for ((f,label) in yLabels) {
            val y = top + (1f-f)*h
            val layout = measure.measure(label,style)
            if (layout.size.width <= left) {
                drawText(layout,topLeft = Offset((left-layout.size.width-gap).coerceAtLeast(0f),y-layout.size.height/2))
            }
            drawLine(c.outline.copy(alpha = .48f),Offset(left,y),Offset(left+w,y),1.dp.toPx())
        }
        val maxLabel = ticks(scale.left,scale.right,5).maxOf { measure.measure(it.second,style).size.width }
        val xLabels = ticks(scale.left,scale.right,axisSlots(w,maxLabel+gap*2))
        var end = -gap
        for ((f,label) in xLabels) {
            val x = left+f*w
            val layout = measure.measure(label,style)
            val x0 = (x-layout.size.width/2).coerceIn(0f,(size.width-layout.size.width).coerceAtLeast(0f))
            if (x0 >= end+gap) {
                drawText(layout,topLeft = Offset(x0,top+h+gap))
                end = x0 + layout.size.width
            }
        }
        fun position(i: Int) = Offset(left+scale.x(i)*w,top+scale.y(i)*h)
        val line = Path()
        var sorted = true
        for (i in scale.range) {
            val p = position(i)
            if (i == scale.range.first) line.moveTo(p.x,p.y) else {
                if (scale.points[i].x < scale.points[i-1].x) sorted = false
                line.lineTo(p.x,p.y)
            }
        }
        if (sorted && scale.left != scale.right) {
            val area = Path().apply { addPath(line); lineTo(left+w,top+h); lineTo(left,top+h); close() }
            drawPath(area,Brush.verticalGradient(listOf(ink.copy(alpha=.17f),Color.Transparent)))
        }
        drawPath(line,ink,style = Stroke(2.dp.toPx(),cap = StrokeCap.Round,join = StrokeJoin.Round))
        if (scale.range.count() <= 18) for (i in scale.range) drawCircle(ink,3.dp.toPx(), position(i))
        val cursor = position(picked)
        drawLine(ink.copy(alpha=.48f),Offset(cursor.x,top),Offset(cursor.x,top+h),1.dp.toPx())
        drawCircle(ink.copy(alpha=.14f),9.dp.toPx(),cursor)
        drawCircle(ink,5.dp.toPx(),cursor)
        drawCircle(c.surface,2.6.dp.toPx(),cursor)
    }
}
