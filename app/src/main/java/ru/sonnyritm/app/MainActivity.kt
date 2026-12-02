package ru.sonnyritm.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.sonnyritm.app.core.design.SleepRhythmTheme
import ru.sonnyritm.app.presentation.AppRoot
import ru.sonnyritm.app.presentation.MainViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.ui.collectAsStateWithLifecycle()
            SleepRhythmTheme {
                AppRoot(viewModel = viewModel, state = state)
            }
        }
    }
}
