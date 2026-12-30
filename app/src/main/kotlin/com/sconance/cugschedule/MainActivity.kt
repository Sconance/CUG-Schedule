package com.sconance.cugschedule

import androidx.core.content.edit
import android.os.Bundle
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.sconance.cugschedule.ui.CugTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.data.LocalCampusSettings
import com.sconance.cugschedule.data.LocalTermSettings
import com.sconance.cugschedule.data.LocalCourseStore
import com.sconance.cugschedule.data.LocalCatalogSettings
import com.sconance.cugschedule.presentation.ScheduleViewModel
import com.sconance.cugschedule.ui.ImportHost
import com.sconance.cugschedule.ui.UpdateHost

class MainActivity : ComponentActivity() {
    private val model by viewModels<ScheduleViewModel> {
        viewModelFactory {
            initializer {
                val debugData = BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "compact"
                ScheduleViewModel(
                    DemoScheduleRepository(
                        LocalCampusSettings(applicationContext),
                        LocalTermSettings(applicationContext),
                        LocalCourseStore(filesDir, showSamples = debugData, seedSamples = false),
                        LocalCatalogSettings(applicationContext, debugData)
                    ),
                    initialTableId = getSharedPreferences("general", MODE_PRIVATE).let {
                        if (it.getBoolean("restoreLast", false)) it.getString("lastTable", null) else null
                    }
                )
            }
        }
    }

    private val dateChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = model.refreshDate()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(this, dateChanges, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        model.refreshDate()
    }

    override fun onStop() {
        unregisterReceiver(dateChanges)
        sendBroadcast(widgetRefresh(this))
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.activeTableId) {
                state.activeTableId?.let { id ->
                    getSharedPreferences("general", MODE_PRIVATE).edit { putString("lastTable", id) }
                }
            }
            CugTheme { UpdateHost { ImportHost(state, model::dispatch, model::weekForConflictCheck) } }
        }
    }
}
