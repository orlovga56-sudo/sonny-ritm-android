package ru.sonnyritm.app.presentation.alarm

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.core.design.SleepRhythmTheme

@RunWith(AndroidJUnit4::class)
class AlarmActiveScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun quietWakeScreenShowsOnlyStopAndQuietCopy() {
        compose.setContent {
            SleepRhythmTheme {
                AlarmActiveScreen(
                    label = "Подъём",
                    hour = 7,
                    minute = 0,
                    snoozeMinutes = 10,
                    canSnooze = false,
                    onStop = {},
                    onSnooze = {},
                )
            }
        }

        compose.onNodeWithText("Остановить звук").assertIsDisplayed()
        compose.onNodeWithText(
            "Тихое пробуждение уже идёт · основной будильник прозвенит в своё время",
        ).assertIsDisplayed()
        compose.onNodeWithText("Отложить на 10 мин").assertDoesNotExist()
    }

    @Test
    fun mainAlarmScreenShowsSnoozeAction() {
        compose.setContent {
            SleepRhythmTheme {
                AlarmActiveScreen(
                    label = "Подъём",
                    hour = 7,
                    minute = 0,
                    snoozeMinutes = 10,
                    canSnooze = true,
                    onStop = {},
                    onSnooze = {},
                )
            }
        }

        compose.onNodeWithText("Выключить").assertIsDisplayed()
        compose.onNodeWithText("Отложить на 10 мин").assertIsDisplayed()
    }
}
