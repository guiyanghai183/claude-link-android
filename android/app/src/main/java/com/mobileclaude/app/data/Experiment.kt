package com.mobileclaude.app.data

import org.json.JSONObject

data class Sample(val x: Double, val y: Double)
data class Metric(val name: String, val axis: String, val count: Int, val points: List<Sample>)
data class Curves(val metrics: List<Metric>, val note: String)

fun RemoteFileEntry.isEventLog() = name.contains("tfevents")
fun RemoteFileEntry.isCurveFile() = !isDirectory && (isEventLog() ||
    name.substringAfterLast('.', "").lowercase() in setOf("csv", "tsv", "json", "jsonl", "ndjson", "log"))

fun parseCurves(json: JSONObject): Curves {
    val items = json.getJSONArray("series")
    val metrics = buildList {
        for (i in 0 until items.length()) {
            val raw = items.getJSONObject(i)
            val rows = raw.getJSONArray("points")
            val points = List(rows.length()) { j ->
                val pair = rows.getJSONArray(j)
                Sample(pair.getDouble(0), pair.getDouble(1))
            }.filter { it.x.isFinite() && it.y.isFinite() }
            if (points.isNotEmpty()) add(Metric(raw.getString("name"), raw.getString("axis"),
                raw.optInt("count", points.size), points))
        }
    }
    return Curves(metrics.sortedByDescending { it.count > 1 }, json.optString("note", ""))
}
