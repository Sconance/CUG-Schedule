package com.sconance.cugschedule

import androidx.core.content.edit
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import com.sconance.cugschedule.presentation.WeekContent
import com.sconance.cugschedule.ui.WallpaperCache
import com.sconance.cugschedule.ui.options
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
    private var restored: Bundle? = null
    override fun onSaveInstanceState(outState: Bundle) {
        val state = model.state.value
        outState.putString("table", state.activeTableId)
        if (!state.followingToday) outState.putInt("week", state.week)
        state.pickedDate?.let { outState.putLong("picked", it.toEpochDay()) }
        super.onSaveInstanceState(outState)
    }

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
                    restoredWeek = restored?.takeIf { it.containsKey("week") }?.getInt("week"),
                    restoredPick = restored?.takeIf { it.containsKey("picked") }?.let { java.time.LocalDate.ofEpochDay(it.getLong("picked")) },
                    initialTableId = restored?.getString("table") ?: getSharedPreferences("general", MODE_PRIVATE).let {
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
        checkNotices()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(this, dateChanges, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        model.refreshDate()
    }

    override fun onTrimMemory(level:Int) {
        super.onTrimMemory(level)
        if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) WallpaperCache.clear()
    }

    override fun onStop() {
        unregisterReceiver(dateChanges)
        if (WidgetChanges.dirty.getAndSet(false)) sendBroadcast(widgetRefresh(this))
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        restored = savedInstanceState
        super.onCreate(savedInstanceState)
        // Hold the system launch surface until the first timetable can paint its background.
        val root = window.decorView
        var ready = false
        val gate = object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (ready) root.viewTreeObserver.removeOnPreDrawListener(this)
                return ready
            }
        }
        root.viewTreeObserver.addOnPreDrawListener(gate)
        root.postDelayed({ if (!ready) { ready = true; root.invalidate() } }, 800L)
        lifecycleScope.launch {
            try {
                val id = model.state.first { it.activeTableId != null || it.content !is WeekContent.Loading }
                    .activeTableId ?: return@launch
                val options = getSharedPreferences("display-$id", 0).options()
                options.photo?.let { WallpaperCache.prepare(applicationContext, it, options.blur) }
                model.state.first { it.content !is WeekContent.Loading }
                kotlinx.coroutines.android.awaitFrame()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // The timetable can still open with its theme background.
            } finally {
                ready = true
                root.invalidate()
            }
        }
        restored = null
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.courseResult, state.tableResult, state.importState) {
                if (state.courseResult is com.sconance.cugschedule.contract.CourseResult.Saved ||
                    state.tableResult is com.sconance.cugschedule.contract.TableResult.Saved ||
                    state.importState is com.sconance.cugschedule.contract.ImportState.Saved)
                {
                    WidgetChanges.dirty.set(true)
                    scheduleNotices()
                    sendBroadcast(widgetRefresh(this@MainActivity))
                    WidgetChanges.dirty.set(false)
                }
            }
            LaunchedEffect(state.activeTableId) {
                state.activeTableId?.let { id ->
                    getSharedPreferences("general", MODE_PRIVATE).edit { putString("lastTable", id) }
                }
            }
            CugTheme { UpdateHost { ImportHost(state, model::dispatch, model::weekForConflictCheck, intent.action?.substringAfterLast('.'),intent) } }
        }
    }
}
