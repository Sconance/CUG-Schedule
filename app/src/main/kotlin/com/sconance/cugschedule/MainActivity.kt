package com.sconance.cugschedule

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.presentation.ScheduleViewModel
import com.sconance.cugschedule.ui.ScheduleScreen

class MainActivity : ComponentActivity() {
    private val model by viewModels<ScheduleViewModel> {
        viewModelFactory {
            initializer { ScheduleViewModel(DemoScheduleRepository()) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            MaterialTheme { ScheduleScreen(state, model::dispatch) }
        }
    }
}
