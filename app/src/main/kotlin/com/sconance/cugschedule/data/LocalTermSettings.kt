package com.sconance.cugschedule.data

import androidx.core.content.edit
import android.content.Context
import com.sconance.cugschedule.contract.Term
import com.sconance.cugschedule.contract.TermSettings
import java.time.LocalDate

class LocalTermSettings(context: Context) : TermSettings {
    private val prefs = context.applicationContext
        .getSharedPreferences("term_settings", Context.MODE_PRIVATE)

    override fun read(default: Term): Term {
        val key = default.id
        return default.copy(
            startDate = LocalDate.ofEpochDay(prefs.getLong("$key.start", default.startDate.toEpochDay())),
            weekCount = prefs.getInt("$key.count", default.weekCount),
            calibratedMonday = if (prefs.contains("$key.anchor")) {
                LocalDate.ofEpochDay(prefs.getLong("$key.anchor", 0L))
            } else null
        )
    }

    override fun save(term: Term) {
        val key = term.id
        prefs.edit {
            putLong("$key.start", term.startDate.toEpochDay())
            putInt("$key.count", term.weekCount)
            if (term.calibratedMonday == null) remove("$key.anchor")
            else putLong("$key.anchor", term.calibratedMonday.toEpochDay())
        }
    }
}
