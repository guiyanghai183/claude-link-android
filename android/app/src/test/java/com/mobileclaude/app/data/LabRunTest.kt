package com.mobileclaude.app.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LabRunTest {
    @Test fun parseDataAndAlignResultsToAvailableSteps() {
        val detail = parseLabDetail(JSONObject("""{
            "series":[{"name":"memory/gib","axis":"step","points":[[1,12],[2,13]]},
                {"name":"train/mean_reward","axis":"step","points":[[1,0.5],[2,1]]}],
            "videos":[{"path":"clip.mp4","step":200,"metrics":{"fell":false}}],
            "swanlab":"https://swanlab.cn/@team/project/runs/demo"
        }"""))
        assertEquals("train/mean_reward",detail.curves.metrics.first().name)
        assertEquals("false",detail.clips.single().stats["fell"])
        assertTrue(detail.swanlab.isNotBlank())
        assertEquals(200L,nearestStep(listOf(400L,200L),300L))
        assertEquals(400L,nearestStep(listOf(400L,200L),null))
        assertNull(nearestStep(emptyList(),2L))
    }

    @Test fun compareOnlySameQuestionAndId() {
        val records = parseLabDetail(JSONObject("""{"series":[],"samples":[
            {"step":12,"id":"one","prompt":"x","response":"b"},
            {"step":0,"id":"two","prompt":"x","response":"other"},
            {"step":0,"id":"one","prompt":"y","response":"wrong"},
            {"step":0,"id":"one","prompt":"x","response":"a"}
        ]}""")).samples
        assertEquals(listOf("a","b"),matchingRollouts(records,records.first()).map { it.response })
    }

    @Test fun indexAndUntrustedLink() {
        val list = parseLabIndex(JSONObject("""{"runs":[{"project":"lab","name":"demo","task":"walk",
            "seed":"0","path":"/example","check":true,"video":true}]}"""))
        assertTrue(list.runs.single().check)
        assertTrue(list.runs.single().title.contains("Seed 0"))
        assertTrue(parseLabDetail(JSONObject("""{"series":[],"swanlab":"https://swanlab.cn.fake/@a/b/runs/1"}""")).swanlab.isEmpty())
    }

    @Test fun reportsAndPartialViews() {
        val index = parseLabIndex(JSONObject("""{"pending":true,"runs":[
            {"project":"lab","name":"demo","path":"/plans/lab/demo","planned":true,"report":true}]}"""))
        assertTrue(index.pending && index.runs.single().planned && index.runs.single().report)
        val run = parseLabDetail(JSONObject("""{"series":[],"hasText":true,"preflight":{
            "objective":"Improve recall","duration":"1 h","dataset":"validation","metrics":{"eval/recall":"higher"}}}"""))
        assertTrue(run.hasText)
        assertEquals("1 h", run.report?.duration)
        assertEquals("higher", run.report?.metrics?.get("eval/recall"))
        val old = parseLabDetail(JSONObject("""{"series":[]}"""))
        assertNull(old.report)
        assertFalse(old.hasText)
    }

    @Test fun cacheExpiresAndEvictsLeastRecentlyUsed() {
        var time = 0L
        val cache = LabCache<String>(2) { time }
        cache.put("A", "one")
        cache.put("B", "two")
        assertTrue(cache.fresh("A"))
        cache.put("C", "three")
        assertNull(cache.peek("B"))
        time = 10_000L
        assertFalse(cache.fresh("A"))
        assertEquals("one", cache.peek("A"))
        cache.clear()
        assertNull(cache.peek("A"))
    }
}
