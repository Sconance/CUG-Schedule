package com.sconance.cugschedule.data

import androidx.core.content.edit
import android.content.Context
import com.sconance.cugschedule.contract.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun TimetableCatalog.encodeCatalog(): String {
    val rows = JSONArray()
    for (table in tables) {
        val t = table.term
        val row = JSONObject().put("name", table.name).put("campus", table.campus.name)
            .put("id", table.id).put("term", t.id).put("start", t.startDate.toString())
            .put("count", t.weekCount).put("archived",table.archived)
        t.calibratedMonday?.let { row.put("anchor", it.toString()) }
        rows.put(row)
    }
    return JSONObject().put("tables", rows).put("default", defaultId).toString()
}

internal fun decodeCatalog(raw: String): TimetableCatalog {
    val root = JSONObject(raw)
    val rows = root.getJSONArray("tables")
    return TimetableCatalog(List(rows.length()) { i ->
        val row = rows.getJSONObject(i)
        val term = Term(row.getString("term"), LocalDate.parse(row.getString("start")),
            row.getInt("count"), row.getString("id"),
            if (row.has("anchor")) LocalDate.parse(row.getString("anchor")) else null)
        Timetable(row.getString("name"), term, Campus.valueOf(row.getString("campus")),row.optBoolean("archived",false))
    }, if (root.has("default")) root.getString("default") else null)
}

class LocalCatalogSettings(context: Context, debug: Boolean) : CatalogSettings {
    private val app = context.applicationContext
    private val prefs = app
        .getSharedPreferences("timetables", Context.MODE_PRIVATE)
    private val key = if (debug) "debug-v1" else "release-v1"

    override fun read() = prefs.getString(key, null)?.let(::decodeCatalog)

    override fun save(catalog: TimetableCatalog) {
        prefs.edit { putString(key, catalog.encodeCatalog()) }
    }

    override suspend fun copyDisplay(from: String, to: String, courseIds: Map<String, String>) {
        withContext(Dispatchers.IO) {
            val original = app.getSharedPreferences("display-$from", 0).all
            if (original.isEmpty()) return@withContext
            app.getSharedPreferences("display-$to", 0).edit {
                for ((name, value) in original) {
                    val target = if (name.startsWith("course:")) {
                        val newId = courseIds[name.removePrefix("course:")] ?: continue
                        "course:$newId"
                    } else name
                    when (value) {
                        is Int -> putInt(target, value)
                        is Boolean -> putBoolean(target, value)
                        is String -> putString(target, value)
                        is Float -> putFloat(target, value)
                        is Long -> putLong(target, value)
                    }
                }
            }
        }
    }

    override suspend fun cleanDeletedTables(catalog: TimetableCatalog, deletedId: String?) {
        withContext(Dispatchers.IO) {
            // Both build variants share preferences. Never remove data owned by the other catalog.
            val other = if (key == "debug-v1") "release-v1" else "debug-v1"
            val otherRaw = prefs.getString(other, null)
            val liveIds = catalog.tables.mapTo(mutableSetOf()) { it.id }
            if (otherRaw != null) {
                val sibling = runCatching { decodeCatalog(otherRaw) }.getOrNull() ?: return@withContext
                liveIds.addAll(sibling.tables.map { it.id })
            }
            fun deleted(id: String): Boolean {
                if (id in liveIds) return false
                if (deletedId != null) return id == deletedId
                return id == "demo" || runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
            }
            ExamBook(app).unlinkDeleted(::deleted)
            if (deletedId == null) Wallpapers(app).prune(liveIds)
            if (deletedId != null) {
                if (deleted(deletedId)) app.deleteSharedPreferences("display-$deletedId")
            } else {
                // Earlier versions did not index display files. Only match generated table IDs.
                app.dataDir.resolve("shared_prefs").list()?.forEach { file ->
                    if (file.startsWith("display-") && file.endsWith(".xml") &&
                        deleted(file.removePrefix("display-").removeSuffix(".xml"))) {
                        app.deleteSharedPreferences(file.removeSuffix(".xml"))
                    }
                }
            }
        }
    }
}
