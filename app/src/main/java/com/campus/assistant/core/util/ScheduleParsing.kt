package com.campus.assistant.core.util

import java.security.MessageDigest

/**
 * 解析教务系统返回的“周次”表达式。
 *
 * 实测样例：
 *  - "1-16周"
 *  - "10周"
 *  - "4-6周(双),7-17周"
 *  - "4-6周,9-15周"
 *  - "1-16周(单)"
 */
object WeekParser {
    private val segments = Regex("[,，;；]")
    private val chinese = Regex("[\\u4e00-\\u9fff()（）\\s]")

    fun parse(zcd: String): List<Int> {
        if (zcd.isBlank()) return emptyList()
        val weeks = sortedSetOf<Int>()
        for (raw in zcd.split(segments)) {
            var seg = raw.trim()
            if (seg.isEmpty()) continue
            val odd = seg.contains("单")
            val even = seg.contains("双")
            seg = seg.replace(chinese, "")
                .replace('~', '-')
                .replace('－', '-')
                .replace('—', '-')
            if (seg.isEmpty()) continue
            val parts = seg.split('-').filter { it.isNotBlank() }
            val start = parts.getOrNull(0)?.toIntOrNull() ?: continue
            val end = parts.getOrNull(1)?.toIntOrNull() ?: start
            if (start <= 0 || end < start || end > 60) continue
            for (w in start..end) {
                if (odd && w % 2 == 0) continue
                if (even && w % 2 == 1) continue
                weeks.add(w)
            }
        }
        return weeks.toList()
    }
}

/** 解析节次文本，如 "1-2节"、"1-3"、"1,3,5"、"1-2,5-6"。 */
object SectionParser {
    private val chinese = Regex("[\\u4e00-\\u9fff\\s()（）]")

    fun parse(text: String): List<Int> {
        if (text.isBlank()) return emptyList()
        val cleaned = text.replace(chinese, "")
            .replace('~', '-')
            .replace('－', '-')
            .replace('，', ',')
            .replace('；', ';')
        val out = sortedSetOf<Int>()
        for (seg in cleaned.split(',', ';')) {
            if (seg.isBlank()) continue
            val parts = seg.split('-').mapNotNull { it.toIntOrNull() }
            if (parts.isEmpty()) continue
            val s = parts[0]
            val e = parts.getOrElse(1) { s }
            if (s in 1..20 && e >= s && e <= 20) out.addAll(s..e)
        }
        return out.toList()
    }
}

/** 同一时间段多门课时的泳道分配（按节次区间重叠聚簇 + 贪心分道）。 */
object ScheduleLanes {
    data class LanePlacement(val lane: Int, val laneCount: Int)

    fun place(spans: List<IntRange>): List<LanePlacement> {
        val n = spans.size
        val result = Array(n) { LanePlacement(0, 1) }
        if (n == 0) return result.toList()
        val order = (0 until n).sortedWith(compareBy({ spans[it].first }, { spans[it].last }))
        var i = 0
        while (i < order.size) {
            var j = i
            var clusterMaxEnd = spans[order[i]].last
            while (j + 1 < order.size && spans[order[j + 1]].first <= clusterMaxEnd) {
                j++
                clusterMaxEnd = maxOf(clusterMaxEnd, spans[order[j]].last)
            }
            val laneEnds = mutableListOf<Int>()
            val assigned = mutableListOf<Pair<Int, Int>>()
            for (k in i..j) {
                val idx = order[k]
                var lane = laneEnds.indexOfFirst { it < spans[idx].first }
                if (lane == -1) {
                    lane = laneEnds.size
                    laneEnds.add(spans[idx].last)
                } else {
                    laneEnds[lane] = spans[idx].last
                }
                assigned.add(idx to lane)
            }
            val count = laneEnds.size
            for ((idx, lane) in assigned) result[idx] = LanePlacement(lane, count)
            i = j + 1
        }
        return result.toList()
    }
}

object Hashing {
    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** 不落盘明文账号的目录名 */
    fun userKey(provider: String, account: String): String =
        sha256Hex("$provider:${account.trim()}").take(16)

    fun maskAccount(account: String): String =
        if (account.length <= 6) account else account.take(3) + "****" + account.takeLast(3)
}
