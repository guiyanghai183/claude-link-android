package com.mobileclaude.app.data

import org.junit.Assert.*
import org.junit.Test

class ChartScaleTest {
    @Test fun smallAndLargePhonesRespectFontScale() {
        assertEquals(1,metricColumns(288f,1f))
        assertEquals(2,metricColumns(358f,1f))
        assertEquals(1,metricColumns(358f,1.45f))
        assertEquals(3,metricColumns(680f,1f))
        assertEquals(4,metricColumns(844f,1f))
        assertEquals(2,axisSlots(120f,55f))
        assertEquals(3,axisSlots(210f,55f))
        assertEquals(5,axisSlots(520f,55f))
    }

    @Test fun tapsFollowRealStepSpacing() {
        val pts = listOf(Sample(0.0,2.0), Sample(1.0,5.0), Sample(80.0,1.0), Sample(100.0,1.0))
        val scope = ChartScale(pts,pts.indices)
        assertEquals(.01f,scope.x(1),.00001f)
        assertEquals(2,scope.nearest(.6f))
        assertEquals(0,scope.nearest(-1f))
        assertEquals(3,scope.nearest(1.1f))
        val part = ChartScale(pts,1..2)
        assertEquals(0f, part.x(1),0f)
        assertEquals(1f, part.y(2),0f)
    }

    @Test fun zoomPreservesAnchorAndCannotPanPastEndpoints() {
        val original = ChartSlice(0f,100f)
        val half = original.move(101,30,2f,0f)
        assertEquals(15..65,half.range)
        assertEquals(0..50,half.move(101,30,1f,1f).range)
        assertEquals(50..100,half.move(101,30,1f,-1f).range)
        assertEquals(original,half.move(101,30,.5f,0f))
        assertEquals(0..2,original.move(101,0,100f,0f).range)
        assertEquals(98..100,original.move(101,100,100f,0f).range)
    }

    @Test fun extremeValuesAndSinglePointAreFinite() {
        assertEquals(.5f,ratioOf(0.0,-Double.MAX_VALUE,Double.MAX_VALUE),0f)
        val pts = listOf(Sample(42.0,0.0))
        val single = ChartScale(pts,0..0)
        assertEquals(.5f,single.x(0),0f)
        assertEquals(.5f,single.y(0),0f)
        assertEquals(0..0,ChartSlice(0f,0f).move(1,0,5f,1f).range)
    }

    @Test fun manySmallGestureDeltasRemainInBounds() {
        val rng = kotlin.random.Random(99)
        for (n in listOf(1,2,3,5,90,720)) {
            var w = ChartSlice(0f,n-1f)
            repeat(1500) {
                val index = w.range.random(rng)
                w = w.move(n,index,.65f+rng.nextFloat(),rng.nextFloat()-.5f)
                assertTrue(w.range.first >= 0 && w.range.last < n)
                assertTrue(w.range.count() >= minOf(3,n))
            }
        }
    }
}
