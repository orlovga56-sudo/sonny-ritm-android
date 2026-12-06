package ru.sonnyritm.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmSoundTest {
    @Test
    fun `legacy keys stay bundled melodies`() {
        val ref = AlarmSoundRef.decode("dawn_light")
        assertEquals(AlarmSoundSource.APP, ref.source)
        assertEquals("dawn_light", ref.identifier)
        assertEquals("dawn_light", ref.storageValue)
    }

    @Test
    fun `system and user refs round trip through the stored string`() {
        val system = AlarmSoundRef.system("content://media/internal/audio/media/42")
        val user = AlarmSoundRef.user("content://com.android.providers.media.documents/document/audio%3A77")
        assertEquals(system, AlarmSoundRef.decode(system.storageValue))
        assertEquals(user, AlarmSoundRef.decode(user.storageValue))
        assertTrue(system.storageValue.startsWith("system:"))
        assertTrue(user.storageValue.startsWith("user:"))
    }

    @Test
    fun `app prefix is accepted and normalised`() {
        val ref = AlarmSoundRef.decode("app:soft_rain")
        assertEquals(AlarmSoundSource.APP, ref.source)
        assertEquals("soft_rain", ref.identifier)
        assertEquals("soft_rain", ref.storageValue)
    }

    @Test
    fun `blank or malformed value falls back to the default melody`() {
        assertEquals(BuiltInAlarmSounds.DEFAULT_KEY, AlarmSoundRef.decode(null).identifier)
        assertEquals(BuiltInAlarmSounds.DEFAULT_KEY, AlarmSoundRef.decode("   ").identifier)
        assertEquals(BuiltInAlarmSounds.DEFAULT_KEY, AlarmSoundRef.decode("system:").identifier)
    }

    @Test
    fun `built-in catalog keys are unique and the default exists`() {
        val keys = BuiltInAlarmSounds.all.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertNotNull(BuiltInAlarmSounds.find(BuiltInAlarmSounds.DEFAULT_KEY))
        assertTrue(BuiltInAlarmSounds.all.size >= 5)
    }
}
