package com.mobileclaude.app.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExperimentTest {
    @Test fun handlesMetricCountsAndEmptySeries() {
        val data = parseCurves(JSONObject("""{"note":"tail","series":[
            {"name":"empty","axis":"i","points":[]},
            {"name":"reward","axis":"global_step","points":[[5,0.3],[8,0.6]],"count":820}
        ]}"""))
        assertEquals("tail", data.note)
        val reward = data.metrics.single()
        assertEquals("global_step", reward.axis)
        assertEquals(820, reward.count)
        assertEquals(Sample(8.0,0.6),reward.points.last())
    }

    @Test fun detectsLogsButKeepsVideosAndFoldersSeparate() {
        val entry = RemoteFileEntry("run.CSV","/run.CSV",false,100,"","")
        assertTrue(entry.isCurveFile())
        assertTrue(entry.copy(name="events.out.tfevents.111").isCurveFile())
        assertTrue(entry.copy(name="eval.jsonl").isCurveFile())
        assertFalse(entry.copy(name="rollout.mp4").isCurveFile())
        assertFalse(entry.copy(isDirectory=true).isCurveFile())
    }
}
