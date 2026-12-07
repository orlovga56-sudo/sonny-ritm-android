package ru.sonnyritm.app.core.alarm

import android.media.AudioAttributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The real alarm and the melody preview must never share audio attributes:
 * the alarm follows STREAM_ALARM, the preview follows STREAM_MUSIC.
 */
class AlarmAudioRoleTest {
    @Test
    fun `the ringing alarm uses the alarm stream`() {
        val role = AlarmAudioRole.ALARM
        assertEquals(AudioAttributes.USAGE_ALARM, role.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SONIFICATION, role.contentType)
        assertTrue("LoudnessEnhancer is an alarm-only feature", role.appliesLoudnessEnhancer)
    }

    @Test
    fun `the preview uses the media stream`() {
        val role = AlarmAudioRole.PREVIEW
        assertEquals(AudioAttributes.USAGE_MEDIA, role.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_MUSIC, role.contentType)
        assertFalse("Preview must stay at normal media loudness", role.appliesLoudnessEnhancer)
    }

    @Test
    fun `preview and alarm never share the same stream`() {
        assertNotEquals(AlarmAudioRole.ALARM.usage, AlarmAudioRole.PREVIEW.usage)
        assertNotEquals(AlarmAudioRole.ALARM.contentType, AlarmAudioRole.PREVIEW.contentType)
    }
}
