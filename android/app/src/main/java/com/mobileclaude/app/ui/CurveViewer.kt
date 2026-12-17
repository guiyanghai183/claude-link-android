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
    val lo = points.minOf { it.y }
    val hi = points.maxOf { it.y }
    val left = points.minOf { it.x }
    val right = points.maxOf { it.x }
    fun fraction(value: Double, low: Double, high: Double): Float =
        if (low == high) .5f else if ((high - low).isInfinite())
            ((value/2-low/2)/(high/2-low/2)).toFloat() else ((value-low)/(high-low)).toFloat()
    fun x(p: Sample) = fraction(p.x,left,right)
    var chosen by remember(points, step) {
        mutableIntStateOf(if (step == null) points.lastIndex else points.indices.minBy { abs(points[it].x - step) })
    }
    val sample = points[chosen]
    val c = MaterialTheme.colorScheme
    val ink = c.primary
    val muted = c.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (chosen == points.lastIndex) "最新值" else "选中值",color = muted,fontSize = 13.sp)
        Text(sample.y.label(), fontWeight = FontWeight.Bold,fontSize = 30.sp, lineHeight = 36.sp)
        Text(metric.axis + "  " + sample.x.label(), color = ink, fontSize = 14.sp)
    }
    Column {
        Text(hi.label(),color = muted,fontSize = 11.sp)
        Canvas(Modifier.fillMaxWidth().height(186.dp).padding(6.dp)
            .semantics { contentDescription = metric.name + "，" + metric.axis + " " + sample.x.label() + "，数值 " + sample.y.label() }
            .pointerInput(points) {
                fun pick(px: Float) {
                    val ratio = px/size.width.coerceAtLeast(1)
                    chosen = points.indices.minBy { abs(x(points[it])-ratio) }
                    onPick(points[chosen].x.toLong())
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pick(down.position.x)
                    horizontalDrag(down.id) { change -> change.consume(); pick(change.position.x) }
                }
            }) {
            val w = size.width
            val h = size.height
            fun position(p: Sample) = Offset(w*x(p), h*(1f-fraction(p.y,lo,hi)))
            repeat(5) { i ->
                drawLine(c.outline.copy(alpha = .45f), Offset(0f,i*h/4), Offset(w,i*h/4), 1f)
            }
            val line = Path()
            points.forEachIndexed { i,p ->
                val pos = position(p)
                if (i == 0) line.moveTo(pos.x,pos.y) else line.lineTo(pos.x,pos.y)
            }
            if (left != right && points.zipWithNext().all { (a,b) -> a.x <= b.x }) {
                val area = Path().apply { addPath(line); lineTo(w,h); lineTo(0f,h); close() }
                drawPath(area,Brush.verticalGradient(listOf(ink.copy(alpha=.18f),Color.Transparent)))
            }
            drawPath(line, ink, style = Stroke(2.dp.toPx(),cap = StrokeCap.Round,join = StrokeJoin.Round))
            val pos = position(sample)
            drawLine(ink.copy(alpha = .45f),Offset(pos.x,0f),Offset(pos.x,h),1.dp.toPx())
            drawCircle(ink,5.dp.toPx(),pos)
            drawCircle(c.surface,2.5.dp.toPx(),pos)
        }
        Text(lo.label(),color = muted,fontSize = 11.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(left.label(),fontSize = 12.sp,color = muted)
            Text(metric.axis,fontSize = 12.sp,color = muted)
            Text(right.label(),fontSize = 12.sp,color = muted)
        }
    }
    HorizontalDivider(color = c.outline.copy(alpha = .55f))
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("最新" to points.last().y, "最低" to lo, "最高" to hi).forEach { (label,value) ->
            Column(Modifier.weight(1f)) {
                Text(label,fontSize = 12.sp,color = muted)
                Text(value.label(),fontSize = 14.sp,fontWeight = FontWeight.SemiBold)
            }
        }
    }
    val count = if (metric.count > points.size) "，显示 " + points.size + " 个采样点" else ""
    Text("共 " + metric.count + " 条记录" + count + "。点按或左右滑动查看数值。",fontSize = 12.sp,color = muted)
}
