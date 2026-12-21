package com.mobileclaude.app.data

import org.json.JSONObject
import kotlin.math.abs

data class LabRun(val project: String, val name: String, val task: String, val seed: String,
                  val path: String, val source: String, val modifiedAt: String,
                  val video: Boolean, val text: Boolean, val check: Boolean,
                  val planned: Boolean = false, val report: Boolean = false) {
    val title get() = if (task.isBlank()) name else task + if (seed.isBlank()) "" else "  ·  Seed $seed"
}

data class LabIndex(val runs: List<LabRun>, val note: String, val pending: Boolean = false)
data class RunClip(val step: Long, val path: String, val title: String, val stats: Map<String,String>)
data class Rollout(val step: Long, val id: String, val kind: String, val prompt: String, val response: String,
                   val reference: String, val evidence: String, val scores: Map<String,String>)
data class Preflight(val objective: String, val duration: String, val dataset: String, val environment: String,
                     val metrics: Map<String, String>, val method: String, val resources: String,
                     val evaluation: String, val notes: String)
data class LabDetail(val curves: Curves, val clips: List<RunClip>, val samples: List<Rollout>, val swanlab: String,
                     val source: String, val report: Preflight? = null, val hasText: Boolean = samples.isNotEmpty(),
                     val hasCurves: Boolean = curves.metrics.isNotEmpty())

/** One server session, small enough to avoid retaining a whole history of responses. */
internal class LabCache<T>(private val limit: Int, private val clock: () -> Long) {
    private val entries = LinkedHashMap<String, Pair<Long, T>>(limit, 0.75f, true)
    fun peek(key: String) = entries[key]?.second
    fun fresh(key: String) = entries[key]?.let { clock() - it.first < 10_000 } == true
    fun put(key: String, value: T) {
        entries[key] = clock() to value
        if (entries.size > limit) entries.remove(entries.keys.first())
    }
    fun clear() = entries.clear()
}

private fun <T> JSONObject.rows(key: String, parse: (JSONObject) -> T): List<T> {
    val arr = optJSONArray(key) ?: return emptyList()
    return List(arr.length()) { parse(arr.getJSONObject(it)) }
}

private fun JSONObject.fields(key: String): Map<String,String> {
    val fields = optJSONObject(key) ?: return emptyMap()
    return fields.keys().asSequence().associateWith { fields.optString(it) }
}

fun parseLabIndex(json: JSONObject) = LabIndex(json.rows("runs") {
    LabRun(it.getString("project"), it.getString("name"), it.optString("task"), it.optString("seed"),
        it.getString("path"), it.optString("source"), it.optString("modifiedAt"),
        it.optBoolean("video"), it.optBoolean("text"), it.optBoolean("check"),
        it.optBoolean("planned"), it.optBoolean("report"))
}, json.optString("note"), json.optBoolean("pending"))

private val primaryMetrics = listOf("train/mean_reward", "train/reward", "train/loss",
    "eval/correct","eval/completion_fraction","eval/ppl","eval/loss","train/falls_per_1000_steps")

fun parseLabDetail(json: JSONObject): LabDetail {
    val data = parseCurves(json)
    val sorted = data.metrics.sortedBy { metric ->
        val rank = primaryMetrics.indexOf(metric.name)
        when {
            rank >= 0 -> rank
            metric.name.startsWith("eval/") -> 10
            metric.name.startsWith("train/") || metric.name.startsWith("loss/") -> 11
            else -> 12
        }
    }
    val url = json.optString("swanlab").takeIf {
        it.matches(Regex("https://swanlab[.]cn/@[\\p{L}\\p{N}_.-]+/(?![.]{1,2}/)[\\p{L}\\p{N}_. -]+/runs/[A-Za-z0-9_-]+"))
    }.orEmpty()
    val report = json.optJSONObject("preflight")?.takeIf { it.optString("objective").isNotBlank() }?.let {
        Preflight(it.optString("objective"), it.optString("duration"), it.optString("dataset"),
            it.optString("environment"), it.fields("metrics"), it.optString("method"),
            it.optString("resources"), it.optString("evaluation"), it.optString("notes"))
    }
    return LabDetail(data.copy(metrics = sorted), json.rows("videos") {
        RunClip(it.getLong("step"), it.getString("path"), it.optString("title"), it.fields("metrics"))
    }, json.rows("samples") {
        Rollout(it.getLong("step"), it.getString("id"), it.optString("kind"), it.optString("prompt"),
            it.optString("response"), it.optString("reference"), it.optString("evidence"), it.fields("scores"))
    }, url, json.optString("metricSource"), report,
        json.optBoolean("hasText", (json.optJSONArray("samples")?.length() ?: 0) > 0),
        json.optBoolean("hasCurves", sorted.isNotEmpty()))
}

fun nearestStep(steps: List<Long>, picked: Long?): Long? =
    if (picked == null) steps.maxOrNull() else steps.minWithOrNull(compareBy<Long> { abs(it - picked) }.thenBy { it })

fun matchingRollouts(samples: List<Rollout>, chosen: Rollout) =
    samples.filter { it.id == chosen.id && it.prompt == chosen.prompt }.sortedBy { it.step }
