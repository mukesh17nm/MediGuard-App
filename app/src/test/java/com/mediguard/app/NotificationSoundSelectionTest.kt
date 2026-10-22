package com.mediguard.app

import com.mediguard.app.notifications.NotificationSoundManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class NotificationSoundSelectionTest {

    @Test
    fun testDefaultSoundMetadataAndConstants() {
        assertEquals("MediGuard Signature (Default)", NotificationSoundManager.DEFAULT_SOUND_NAME)
        assertEquals("mediguard_reminders_sound_only", NotificationSoundManager.CHANNEL_ID_SOUND_ONLY)
        assertEquals("mediguard_reminders_sound_vibrate", NotificationSoundManager.CHANNEL_ID_SOUND_VIBRATE)
        assertEquals("mediguard_reminders_silent", NotificationSoundManager.CHANNEL_ID_SILENT)
        assertEquals("mediguard_reminders_default", NotificationSoundManager.CHANNEL_ID_DEFAULT)
        assertEquals("mediguard_reminders_alarm", NotificationSoundManager.CHANNEL_ID_ALARM)

        assertEquals(0, NotificationSoundManager.SOUND_ONLY)
        assertEquals(1, NotificationSoundManager.SOUND_AND_VIBRATION)
        assertEquals(2, NotificationSoundManager.SILENT)
    }

    @Test
    fun testDefaultAudioFileAssetIntegrity() {
        val soundFile = File("src/main/res/raw/mediguard_default_notification.wav")
        val altPath = File("app/src/main/res/raw/mediguard_default_notification.wav")
        val file = if (soundFile.exists()) soundFile else altPath

        assertTrue("Default sound asset file must exist in res/raw", file.exists())
        assertTrue("Default sound asset size should be > 50KB (actual: ${file.length()} bytes)", file.length() > 50_000)

        // Read and verify standard WAV RIFF header
        FileInputStream(file).use { stream ->
            val headerBytes = ByteArray(44)
            val read = stream.read(headerBytes)
            assertEquals(44, read)

            val riffHeader = String(headerBytes, 0, 4, Charsets.US_ASCII)
            val waveFormat = String(headerBytes, 8, 4, Charsets.US_ASCII)
            assertEquals("RIFF", riffHeader)
            assertEquals("WAVE", waveFormat)

            // Audio format (byte 20-21: 1 for uncompressed PCM)
            val bb = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
            val audioFormat = bb.getShort(20)
            val numChannels = bb.getShort(22)
            val sampleRate = bb.getInt(24)
            val bitsPerSample = bb.getShort(34)

            assertEquals(1.toShort(), audioFormat) // PCM
            assertEquals(1.toShort(), numChannels) // Mono
            assertEquals(44100, sampleRate) // 44.1 kHz
            assertEquals(16.toShort(), bitsPerSample) // 16-bit
        }
    }

    @Test
    fun testNotificationSoundManagerMethodsAvailable() {
        val methods = NotificationSoundManager::class.java.methods.map { it.name }
        assertTrue(methods.contains("getDefaultSoundUri"))
        assertTrue(methods.contains("getCustomSoundUri"))
        assertTrue(methods.contains("getActiveSoundUri"))
        assertTrue(methods.contains("getSoundDisplayName"))
        assertTrue(methods.contains("setCustomSoundUri"))
        assertTrue(methods.contains("resetToDefaultSound"))
        assertTrue(methods.contains("getActiveChannelId"))
        assertTrue(methods.contains("setupNotificationChannels"))
    }
}
