package com.sconance.cugschedule.data

import android.content.Context
import com.sconance.cugschedule.contract.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal fun TimetableCatalog.encodeCatalog(): String {
    val rows = JSONArray()
    for (table in tables) {
        val t = table.term
        val row = JSONObject().put("name", table.name).put("campus", table.campus.name)
            .put("id", table.id).put("term", t.id).put("start", t.startDate.toString())
            .put("count", t.weekCount)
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
        Timetable(row.getString("name"), term, Campus.valueOf(row.getString("campus")))
    }, if (root.has("default")) root.getString("default") else null)
}

class LocalCatalogSettings(context: Context, debug: Boolean) : CatalogSettings {
    private val prefs = context.applicationContext
        .getSharedPreferences("timetables", Context.MODE_PRIVATE)
    private val key = if (debug) "debug-v1" else "release-v1"

    override fun read() = prefs.getString(key, null)?.let(::decodeCatalog)

    override fun save(catalog: TimetableCatalog) {
        prefs.edit().putString(key, catalog.encodeCatalog()).apply()
    }
}
