package com.campus.assistant.ui.electricity

/** 一段三次贝塞尔曲线的起止点与控制点（x 按时间轴比例排布，y 为余额换算后的像素坐标）。 */
data class CurveSegment(
    val startX: Float,
    val startY: Float,
    val c1x: Float,
    val c1y: Float,
    val c2x: Float,
    val c2y: Float,
    val endX: Float,
    val endY: Float
)

/**
 * 单调三次 Hermite 插值（Fritsch–Carlson）。
 *
 * 目的：把折线平滑成“曲线”，同时保证每段曲线严格落在相邻两个数据点构成的矩形内，
 * 不会像 Catmull-Rom 那样在数据点之外过冲、回勾，也不会出现数据里不存在的拐弯；
 * 余额持平或单调变化的区间保持平直/单调。
 */
object MonotoneCurve {

    fun segments(xs: List<Float>, ys: List<Float>): List<CurveSegment> {
        require(xs.size == ys.size) { "xs and ys must have the same size" }
        val n = xs.size
        if (n < 2) return emptyList()

        val h = FloatArray(n - 1) { xs[it + 1] - xs[it] }
        val d = FloatArray(n - 1) { i ->
            if (h[i] == 0f) 0f else (ys[i + 1] - ys[i]) / h[i]
        }

        // 初始切线：内部取相邻割线的加权调和平均（异号则取 0，即极值点处水平过渡）
        val m = FloatArray(n)
        m[0] = d[0]
        m[n - 1] = d[n - 2]
        for (i in 1 until n - 1) {
            val d0 = d[i - 1]
            val d1 = d[i]
            m[i] = if (d0 * d1 <= 0f) 0f else {
                val w1 = 2f * h[i] + h[i - 1]
                val w2 = h[i] + 2f * h[i - 1]
                (w1 + w2) / (w1 / d0 + w2 / d1)
            }
        }

        // Fritsch–Carlson 单调性约束：修正后每段曲线不会超出相邻两点的 y 范围
        for (i in 0 until n - 1) {
            val di = d[i]
            if (di == 0f) {
                m[i] = 0f
                m[i + 1] = 0f
                continue
            }
            var alpha = m[i] / di
            var beta = m[i + 1] / di
            if (alpha < 0f) {
                m[i] = 0f
                alpha = 0f
            }
            if (beta < 0f) {
                m[i + 1] = 0f
                beta = 0f
            }
            val s = alpha * alpha + beta * beta
            if (s > 9f) {
                val tau = 3f / kotlin.math.sqrt(s)
                m[i] = tau * alpha * di
                m[i + 1] = tau * beta * di
            }
        }

        return (0 until n - 1).map { i ->
            val dx = h[i]
            CurveSegment(
                startX = xs[i],
                startY = ys[i],
                c1x = xs[i] + dx / 3f,
                c1y = ys[i] + m[i] * dx / 3f,
                c2x = xs[i + 1] - dx / 3f,
                c2y = ys[i + 1] - m[i + 1] * dx / 3f,
                endX = xs[i + 1],
                endY = ys[i + 1]
            )
        }
    }
}
