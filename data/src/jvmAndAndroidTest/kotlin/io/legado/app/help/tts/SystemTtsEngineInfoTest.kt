package io.legado.app.help.tts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SystemTtsEngineInfoTest {

    @Test
    fun configKeepsPackageName() {
        val config = SystemTtsEngineInfo("Multi\"TTS", "org.nobody.multitts").toEngineConfig()

        assertEquals("org.nobody.multitts", SystemTtsEngineInfo.packageNameOf(config))
        assertFalse(SystemTtsEngineInfo.isSystemDefault(config))
    }

    @Test
    fun readsConfigWrittenByOldVersion() {
        val oldConfig = """{"title":"MultiTTS","value":"org.nobody.multitts"}"""
        val oldDefault = """{"title":"系统默认","value":""}"""

        assertEquals("org.nobody.multitts", SystemTtsEngineInfo.packageNameOf(oldConfig))
        assertNull(SystemTtsEngineInfo.packageNameOf(oldDefault))
        assertTrue(SystemTtsEngineInfo.isSystemDefault(oldDefault))
    }

    @Test
    fun onlineEngineIdIsNotSystemEngine() {
        assertNull(SystemTtsEngineInfo.packageNameOf("1700000000000"))
        assertFalse(SystemTtsEngineInfo.isSystemDefault("1700000000000"))
        assertTrue(SystemTtsEngineInfo.isSystemDefault(null))
    }
}
