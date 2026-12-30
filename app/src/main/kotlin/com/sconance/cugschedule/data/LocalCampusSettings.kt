package com.sconance.cugschedule.data

import androidx.core.content.edit
import android.content.Context
import com.sconance.cugschedule.contract.Campus
import com.sconance.cugschedule.contract.CampusSettings

class LocalCampusSettings(context: Context) : CampusSettings {
    private val prefs = context.applicationContext
        .getSharedPreferences("timetable_campus", Context.MODE_PRIVATE)

    override fun read(timetableId: String): Campus {
        val name = prefs.getString(timetableId, null)
        return Campus.entries.find { it.name == name } ?: Campus.NANWANGSHAN
    }

    override fun save(timetableId: String, campus: Campus) {
        prefs.edit { putString(timetableId, campus.name) }
    }
}
