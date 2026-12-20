package com.mobileclaude.app.ui

import com.mobileclaude.app.data.LabRun
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class CopyNameTest {
    private val run = LabRun("games", "train-s42", "迷宫", "42", "/run", "RAM", "", false, false, true)

    @Test fun rawNamesDoNotIncludeSeedSourceOrCheckLabels() {
        assertEquals(listOf("任务名" to "迷宫", "运行名" to "train-s42", "项目名" to "games"), run.copyNames())
        val longName = "long-experiment-".repeat(16)
        assertEquals(longName, run.copy(task = longName).copyNames().first().second)
    }

    @Test fun missingOrDuplicateTaskUsesTheRunNameOnce() {
        assertEquals(listOf("任务名" to "train-s42", "项目名" to "games"), run.copy(task = "").copyNames())
        assertEquals(2, run.copy(task = run.name).copyNames().size)
    }

    @Test fun stripsOnlyTheSchedulerLabelAndKeepsActualSuffix() {
        assertEquals("night-check-a5", queueTaskName("[夜间正式 ← 测试 #437] night-check-a5"))
        assertEquals("night-check-a5 [测试]", queueTaskName("[日间测试 → #436] night-check-a5 [测试]"))
        assertEquals("[RL] run  01", queueTaskName("[RL] run  01"))
    }

    @Test fun shiftLeftIsOneModifiedCursorKey() {
        assertArrayEquals(byteArrayOf(27, 91, 49, 59, 50, 68), CODEX_SHIFT_LEFT.toByteArray())
    }
}
