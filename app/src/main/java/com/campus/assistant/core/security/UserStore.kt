package com.campus.assistant.core.security

import android.content.Context
import com.campus.assistant.data.edu.TimetableData
import com.google.gson.Gson
import java.io.File

/** 每个用户独立的本地缓存目录：files/users/<userKey>/，退出登录整目录删除。 */
class UserStore(context: Context) {
    private val gson = Gson()
    private val root = File(context.filesDir, "users")

    private fun dir(key: String): File = File(root, key).apply { if (!exists()) mkdirs() }

    private fun file(key: String, name: String): File = File(dir(key), name)

    fun saveTimetable(key: String, data: TimetableData) {
        val name = "timetable_${data.xnm}_${data.xqm}.json"
        runCatching { file(key, name).writeText(gson.toJson(data)) }
    }

    fun loadTimetable(key: String, xnm: String, xqm: String): TimetableData? {
        val f = file(key, "timetable_${xnm}_${xqm}.json")
        if (!f.exists()) return null
        return runCatching { gson.fromJson(f.readText(), TimetableData::class.java) }.getOrNull()
    }

    fun cachedTimetableCount(key: String): Int =
        File(root, key).listFiles { f -> f.name.startsWith("timetable_") && f.name.endsWith(".json") }?.size ?: 0

    fun loadMeta(key: String): UserMeta {
        val f = file(key, "meta.json")
        if (!f.exists()) return UserMeta()
        val meta = runCatching { gson.fromJson(f.readText(), UserMeta::class.java) }.getOrNull() ?: return UserMeta()
        return UserMeta(
            lastTermKey = meta.lastTermKey,
            semesterStartByTerm = meta.semesterStartByTerm ?: emptyMap(),
            entryYear = meta.entryYear
        )
    }

    fun saveMeta(key: String, meta: UserMeta) {
        runCatching { file(key, "meta.json").writeText(gson.toJson(meta)) }
    }

    fun clearUser(key: String) {
        runCatching { File(root, key).deleteRecursively() }
    }

    /** 通用 JSON 文件存取（用于常用设备、进行中订单等非课表数据）。 */
    fun saveJson(key: String, name: String, value: Any?) {
        runCatching { file(key, name).writeText(gson.toJson(value)) }
    }

    fun <T> loadJson(key: String, name: String, type: java.lang.reflect.Type): T? {
        val f = file(key, name)
        if (!f.exists()) return null
        return runCatching { gson.fromJson<T>(f.readText(), type) }.getOrNull()
    }
}

data class UserMeta(
    val lastTermKey: String? = null,
    val semesterStartByTerm: Map<String, Long>? = null,
    val entryYear: Int? = null
)
