package com.campus.assistant.data.edu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoOpsTest {

    @Test
    fun add_trimsText_andAssignsId() {
        val list = TodoOps.add(emptyList(), "  写高数作业  ", "2026-12-29", now = 100L, id = "t1")
        assertEquals(1, list.size)
        val item = list[0]
        assertEquals("t1", item.id)
        assertEquals("写高数作业", item.text)
        assertEquals("2026-12-29", item.date)
        assertEquals(false, item.done)
        assertEquals(100L, item.createdAt)
    }

    @Test
    fun add_ignoresBlank_andTruncatesLongText() {
        assertTrue(TodoOps.add(emptyList(), "   ", "2026-12-29").isEmpty())
        val long = "字".repeat(80)
        val list = TodoOps.add(emptyList(), long, "2026-12-29", id = "t2")
        assertEquals(TodoOps.MAX_TEXT_LENGTH, list[0].text.length)
    }

    @Test
    fun toggle_onlyChangesTarget() {
        val list = listOf(
            TodoItem(id = "a", date = "2026-12-29", text = "A", done = false, createdAt = 1),
            TodoItem(id = "b", date = "2026-12-29", text = "B", done = false, createdAt = 2)
        )
        val toggled = TodoOps.toggle(list, "b")
        assertEquals(false, toggled[0].done)
        assertEquals(true, toggled[1].done)
        // 再次切换恢复未完成
        assertEquals(false, TodoOps.toggle(toggled, "b")[1].done)
    }

    @Test
    fun remove_dropsOnlyTarget() {
        val list = listOf(
            TodoItem(id = "a", date = "2026-12-29", text = "A"),
            TodoItem(id = "b", date = "2026-12-29", text = "B")
        )
        assertEquals(listOf("b"), TodoOps.remove(list, "a").map { it.id })
    }

    @Test
    fun forDate_filtersByDate_putsUndoneFirst_thenByCreatedAt() {
        val list = listOf(
            TodoItem(id = "done", date = "2026-12-29", text = "已完成", done = true, createdAt = 1),
            TodoItem(id = "late", date = "2026-12-29", text = "后建", done = false, createdAt = 30),
            TodoItem(id = "early", date = "2026-12-29", text = "先建", done = false, createdAt = 10),
            TodoItem(id = "other", date = "2026-12-30", text = "明天", done = false, createdAt = 5)
        )
        assertEquals(listOf("early", "late", "done"), TodoOps.forDate(list, "2026-12-29").map { it.id })
    }

    @Test
    fun forDate_emptyWhenNoMatch() {
        val list = listOf(TodoItem(id = "a", date = "2026-12-29", text = "A"))
        assertTrue(TodoOps.forDate(list, "2026-12-31").isEmpty())
    }

    @Test
    fun add_doesNotMutateOriginalList() {
        val original = ArrayList<TodoItem>()
        val list = TodoOps.add(original, "A", "2026-12-29", id = "a")
        assertTrue(original.isEmpty())
        assertEquals(1, list.size)
        assertSame(original, original)
    }
}
