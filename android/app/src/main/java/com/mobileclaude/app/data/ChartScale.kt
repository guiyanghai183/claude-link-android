package com.mobileclaude.app.data

import kotlin.math.abs
import kotlin.math.roundToInt

// Keep real step spacing even when the server has sampled a long series.
internal fun ratioOf(value: Double, low: Double, high: Double): Float = when {
    low == high -> .5f
    (high - low).isInfinite() -> ((value/2 - low/2) / (high/2 - low/2)).toFloat()
    else -> ((value-low)/(high-low)).toFloat()
}.coerceIn(0f,1f)

internal data class ChartSlice(val start: Float, val span: Float) {
    val range: IntRange get() = start.roundToInt()..(start + span).roundToInt()
    fun move(count: Int, anchor: Int, factor: Float, pan: Float): ChartSlice {
        val last = count - 1f
        if (last <= 1f || !factor.isFinite() || factor <= 0 || !pan.isFinite()) return this
        val next = (span / factor).coerceIn(minOf(2f, last), last)
        val focus = (anchor - start).coerceIn(0f,span)
        val offset = start + focus * (1f - next / span) - pan * next
        return ChartSlice(offset.coerceIn(0f,last - next),next)
    }
}

internal class ChartScale(val points: List<Sample>, val range: IntRange) {
    val left = range.minOf { points[it].x }
    val right = range.maxOf { points[it].x }
    val low = range.minOf { points[it].y }
    val high = range.maxOf { points[it].y }
    fun x(i: Int) = ratioOf(points[i].x,left,right)
    fun y(i: Int) = 1f - ratioOf(points[i].y,low,high)
    fun nearest(fraction: Float) = range.minBy { abs(x(it) - fraction) }
}

internal fun metricColumns(widthDp: Float, fontScale: Float): Int = when {
    widthDp / fontScale < 308f -> 1
    widthDp / fontScale < 550f -> 2
    widthDp / fontScale < 810f -> 3
    else -> 4
}

internal fun axisSlots(pixels: Float, labelPixels: Float): Int {
    val fit = (pixels / labelPixels.coerceAtLeast(1f)).toInt()
    return when { fit >= 5 -> 5; fit >= 3 -> 3; fit >= 2 -> 2; else -> 1 }
}
