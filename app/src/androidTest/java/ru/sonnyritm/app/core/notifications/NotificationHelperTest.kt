package ru.sonnyritm.app.core.notifications

import android.app.Notification
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds

@RunWith(AndroidJUnit4::class)
class NotificationHelperTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val alarm = Alarm(
        id = 1L,
        hour = 7,
        minute = 0,
        label = "Подъём",
        soundKey = "dawn_light",
        volume = 0.8f,
        fallbackSoundKey = BuiltInAlarmSounds.DEFAULT_KEY,
        gradual = true,
        windowMinutes = 10,
        enabled = true,
        repeatWeekly = true,
        snoozeMinutes = 10,
        scheduleRevision = 1L,
    )

    @Test
    fun quietWakeNotificationIsFullScreenAndOffersOnlyStop() {
        val n = NotificationHelper.alarmNotification(
            context = context,
            alarm = alarm,
            fullScreen = true,
            quietWake = true,
        )

        assertNotNull("Smart Wake must open the alarm screen over the keyguard", n.fullScreenIntent)
        assertEquals(1, n.actions.size)
        assertEquals("Остановить звук", n.actions[0].title.toString())
        val text = n.extras.getString(Notification.EXTRA_TEXT).orEmpty()
        assertTrue("Unexpected Smart Wake text: $text", text.startsWith("Тихое пробуждение уже началось"))
    }

    @Test
    fun mainAlarmNotificationKeepsSnoozeAndStop() {
        val n = NotificationHelper.alarmNotification(
            context = context,
            alarm = alarm,
            fullScreen = true,
            quietWake = false,
        )

        assertNotNull("Main alarm must open the alarm screen over the keyguard", n.fullScreenIntent)
        assertEquals(listOf("Отложить", "Выключить"), n.actions.map { it.title.toString() })
        val text = n.extras.getString(Notification.EXTRA_TEXT).orEmpty()
        assertTrue("Unexpected main alarm text: $text", text.startsWith("Пора просыпаться"))
    }

    @Test
    fun selfCheckNotificationIsNotFullScreenAndOffersOnlyStopCheck() {
        val n = NotificationHelper.alarmNotification(
            context = context,
            alarm = alarm,
            fullScreen = false,
            selfCheck = true,
        )

        assertNull("Self-check must never be full-screen", n.fullScreenIntent)
        assertEquals(listOf("Остановить проверку"), n.actions.map { it.title.toString() })
        val text = n.extras.getString(Notification.EXTRA_TEXT).orEmpty()
        assertTrue("Unexpected self-check text: $text", text.startsWith("Идёт проверка звука"))
    }
}
