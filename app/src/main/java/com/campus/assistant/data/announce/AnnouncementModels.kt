package com.campus.assistant.data.announce

import com.google.gson.JsonParser

/** 一条应用公告。内容只做纯文本展示，不解析 HTML。 */
data class Announcement(
    val id: String = "",
    val title: String = "",
    val body: String = "",
    val time: String = "",
    /** info（普通通知）/ important（重要）/ warning（提醒） */
    val level: String = "info",
    val pinned: Boolean = false,
    /** 过期时间（毫秒时间戳），0 表示长期有效 */
    val expiresAt: Long = 0L,
    /** 可选的 https 链接，仅允许白名单域名 */
    val link: String? = null
)

data class AnnouncementDoc(
    val version: Int = 1,
    val updatedAt: String = "",
    val items: List<Announcement> = emptyList()
)

/** 公告字段校验、链接白名单与展示顺序规则。 */
object AnnouncementRules {
    const val MAX_ITEMS = 20
    const val MAX_ID = 48
    const val MAX_TITLE = 80
    const val MAX_BODY = 2000
    const val MAX_TIME = 40
    const val MAX_UPDATED_AT = 40
    const val MAX_DOC_BYTES = 256 * 1024

    val LEVELS = setOf("info", "important", "warning")

    /** 公告里允许打开的链接域名，防止被写入钓鱼/下载站点。 */
    val ALLOWED_LINK_HOSTS = setOf(
        "github.com",
        "www.github.com",
        "yuxiajianwen.github.io"
    )

    /**
     * 只接受 https 且域名在白名单内的链接；其余（http、javascript、数据地址、未知域名）一律返回 null。
     */
    fun safeLink(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > 300) return null
        if (!text.startsWith("https://", ignoreCase = true)) return null
        val rest = text.substringAfter("://")
        if (rest.any { it.isWhitespace() || it == '@' || it == '\\' }) return null
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringBefore(':').lowercase()
        if (host !in ALLOWED_LINK_HOSTS) return null
        return text
    }

    fun isExpired(item: Announcement, nowMillis: Long): Boolean =
        item.expiresAt > 0L && item.expiresAt <= nowMillis

    /** 过滤已过期公告，置顶的排在前面，其余保持文档中的顺序。 */
    fun visible(items: List<Announcement>, nowMillis: Long): List<Announcement> =
        items.filter { !isExpired(it, nowMillis) }.sortedByDescending { it.pinned }

    fun unread(items: List<Announcement>, readIds: Set<String>): List<Announcement> =
        items.filter { it.id !in readIds }
}

/**
 * 解析公告 JSON。任何一条记录字段不合法都整体拒绝（失败关闭），避免只展示半截被篡改的内容。
 * 必须在校验签名通过后再调用。
 */
object AnnouncementParser {

    fun parse(json: String): AnnouncementDoc? {
        if (json.isBlank() || json.toByteArray(Charsets.UTF_8).size > AnnouncementRules.MAX_DOC_BYTES) return null
        return try {
            val root = JsonParser.parseString(json)
            if (!root.isJsonObject) return null
            val obj = root.asJsonObject
            val version = obj.get("version")?.takeIf { it.isJsonPrimitive }?.asInt ?: return null
            if (version != 1) return null
            val updatedAt = obj.get("updatedAt")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (updatedAt.length > AnnouncementRules.MAX_UPDATED_AT) return null
            val arr = obj.get("items")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
            if (arr.size() > AnnouncementRules.MAX_ITEMS) return null

            val items = ArrayList<Announcement>(arr.size())
            val seen = HashSet<String>()
            for (el in arr) {
                if (!el.isJsonObject) return null
                val o = el.asJsonObject
                val id = o.string("id")?.trim().orEmpty()
                val title = o.string("title")?.trim().orEmpty()
                val body = o.string("body")?.trim().orEmpty()
                val time = o.string("time")?.trim().orEmpty()
                val level = (o.string("level") ?: "info").trim().lowercase()
                if (id.isEmpty() || id.length > AnnouncementRules.MAX_ID || !seen.add(id)) return null
                if (title.isEmpty() || title.length > AnnouncementRules.MAX_TITLE) return null
                if (body.isEmpty() || body.length > AnnouncementRules.MAX_BODY) return null
                if (time.length > AnnouncementRules.MAX_TIME) return null
                if (level !in AnnouncementRules.LEVELS) return null
                val pinned = o.get("pinned")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
                val expiresAt = o.get("expiresAt")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
                if (expiresAt < 0L) return null
                // 非法链接只丢弃链接，不影响公告正文展示
                val link = AnnouncementRules.safeLink(o.string("link"))
                items.add(
                    Announcement(
                        id = id,
                        title = title,
                        body = body,
                        time = time,
                        level = level,
                        pinned = pinned,
                        expiresAt = expiresAt,
                        link = link
                    )
                )
            }
            AnnouncementDoc(version = version, updatedAt = updatedAt, items = items)
        } catch (e: Exception) {
            null
        }
    }

    private fun com.google.gson.JsonObject.string(key: String): String? {
        val v = get(key) ?: return null
        if (v.isJsonNull || !v.isJsonPrimitive) return null
        return try { v.asString } catch (e: Exception) { null }
    }
}
