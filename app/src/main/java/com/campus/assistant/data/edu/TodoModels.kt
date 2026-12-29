package com.campus.assistant.data.edu

import java.util.UUID

/** 一条自定义待办：date 为 yyyy-MM-dd，仅按日期属于“今日”。 */
data class TodoItem(
    val id: String = "",
    val date: String = "",
    val text: String = "",
    val done: Boolean = false,
    val createdAt: Long = 0L
)

/** Gson 序列化包装（todos.json）。 */
data class TodoList(val items: List<TodoItem> = emptyList())

/** 待办的纯函数操作，便于单元测试；所有操作都返回新列表。 */
object TodoOps {
    const val MAX_TEXT_LENGTH = 60

    fun add(
        items: List<TodoItem>,
        rawText: String,
        date: String,
        now: Long = System.currentTimeMillis(),
        id: String = UUID.randomUUID().toString()
    ): List<TodoItem> {
        val text = rawText.trim().take(MAX_TEXT_LENGTH)
        if (text.isEmpty()) return items
        return items + TodoItem(id = id, date = date, text = text, done = false, createdAt = now)
    }

    fun toggle(items: List<TodoItem>, id: String): List<TodoItem> =
        items.map { if (it.id == id) it.copy(done = !it.done) else it }

    fun remove(items: List<TodoItem>, id: String): List<TodoItem> =
        items.filterNot { it.id == id }

    /** 某天的待办：未完成在前、已完成在后，同组按创建时间排序。 */
    fun forDate(items: List<TodoItem>, date: String): List<TodoItem> =
        items.filter { it.date == date }
            .sortedWith(compareBy<TodoItem> { it.done }.thenBy { it.createdAt })
}
