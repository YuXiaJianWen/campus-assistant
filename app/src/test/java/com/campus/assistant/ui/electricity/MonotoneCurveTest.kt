package com.campus.assistant.ui.electricity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class MonotoneCurveTest {

    /** 对每一段：控制点必须落在首尾点围成的矩形内（不会过冲/回勾），x 单调递增且不越界。 */
    private fun assertNoOvershoot(xs: List<Float>, ys: List<Float>) {
        val segments = MonotoneCurve.segments(xs, ys)
        assertEquals(xs.size - 1, segments.size)
        segments.forEachIndexed { i, s ->
            val x0 = xs[i]
            val x1 = xs[i + 1]
            val y0 = ys[i]
            val y1 = ys[i + 1]
            val loY = min(y0, y1)
            val hiY = max(y0, y1)
            assertEquals(x0, s.startX, 0f)
            assertEquals(y0, s.startY, 0f)
            assertEquals(x1, s.endX, 0f)
            assertEquals(y1, s.endY, 0f)
            assertTrue("c1x in segment $i", s.c1x in x0..x1)
            assertTrue("c2x in segment $i", s.c2x in x0..x1)
            assertTrue("c1y=$ {s.c1y} out of [$loY,$hiY] in segment $i", s.c1y in loY..hiY)
            assertTrue("c2y=$ {s.c2y} out of [$loY,$hiY] in segment $i", s.c2y in loY..hiY)
        }
    }

    @Test
    fun monotoneDecreasing_hasNoOvershootAndNoFakeBend() {
        // 模拟截图中余额持续下降、时间间隔不均匀的记录
        val xs = listOf(10f, 40f, 120f, 200f, 230f)
        val ys = listOf(100f, 140f, 170f, 190f, 210f)
        assertNoOvershoot(xs, ys)
        val segments = MonotoneCurve.segments(xs, ys)
        // 每段控制点 y 单调不减（像素坐标：余额下降 → y 增大），切线方向与割线一致
        segments.forEachIndexed { i, s ->
            assertTrue("c1y>=startY segment $i", s.c1y >= s.startY)
            assertTrue("c2y>=c1y segment $i", s.c2y >= s.c1y)
            assertTrue("endY>=c2y segment $i", s.endY >= s.c2y)
        }
    }

    @Test
    fun localMaximum_tangentIsHorizontalAndStaysInside() {
        // 先升后降的极值点：切线为 0，不会在峰顶外冲出
        val xs = listOf(0f, 50f, 100f, 150f)
        val ys = listOf(200f, 100f, 120f, 180f)
        assertNoOvershoot(xs, ys)
        val segments = MonotoneCurve.segments(xs, ys)
        // 顶点在 index 1：前一段 c2y 与后一段 c1y 都应等于顶点 y=100（水平切线）
        assertEquals(100f, segments[0].c2y, 1e-3f)
        assertEquals(100f, segments[1].c1y, 1e-3f)
    }

    @Test
    fun flatSegment_staysFlat() {
        val xs = listOf(0f, 10f, 20f, 30f)
        val ys = listOf(100f, 100f, 100f, 100f)
        assertNoOvershoot(xs, ys)
        MonotoneCurve.segments(xs, ys).forEach { s ->
            assertEquals(100f, s.c1y, 0f)
            assertEquals(100f, s.c2y, 0f)
        }
    }

    @Test
    fun twoPoints_isStraightLine() {
        val xs = listOf(10f, 110f)
        val ys = listOf(50f, 150f)
        val segments = MonotoneCurve.segments(xs, ys)
        assertEquals(1, segments.size)
        val s = segments[0]
        assertEquals(50f + (150f - 50f) * 1f / 3f, s.c1y, 1e-3f)
        assertEquals(50f + (150f - 50f) * 2f / 3f, s.c2y, 1e-3f)
    }

    @Test
    fun lastPoint_neverHooksBeyondFinalValue() {
        // 截图中末尾出现“先降到最低再拐弯”的情况：最后一段的控制点不会低于终点 y
        val xs = listOf(0f, 100f, 101f, 400f)
        val ys = listOf(100f, 150f, 160f, 158f)
        assertNoOvershoot(xs, ys)
    }

    @Test
    fun fewerThanTwoPoints_returnsEmpty() {
        assertTrue(MonotoneCurve.segments(emptyList(), emptyList()).isEmpty())
        assertTrue(MonotoneCurve.segments(listOf(1f), listOf(2f)).isEmpty())
    }

    @Test
    fun duplicateX_doesNotBreakBounds() {
        val xs = listOf(0f, 0f, 10f, 20f)
        val ys = listOf(100f, 120f, 130f, 125f)
        assertNoOvershoot(xs, ys)
    }
}
