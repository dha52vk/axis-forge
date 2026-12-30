package com.dha.axisforge.engine

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EvdevKeyMapperTest {

    @Test
    fun evdevToKeyName_mapsKnownCodesAndReturnsNullForUnknown() {
        assertEquals("BTN_LEFT", EvdevKeyMapper.evdevToKeyName(0x110))
        assertEquals("BTN_RIGHT", EvdevKeyMapper.evdevToKeyName(0x111))
        assertEquals("KEY_SPACE", EvdevKeyMapper.evdevToKeyName(57))
        assertEquals("KEY_LEFTSHIFT", EvdevKeyMapper.evdevToKeyName(42))
        assertEquals("KEY_LEFTCTRL", EvdevKeyMapper.evdevToKeyName(29))
        assertNull(EvdevKeyMapper.evdevToKeyName(99999))
    }

    @Test
    fun normalize_resolvesAliasesAndWhitespace() {
        assertEquals("KEY_GRAVE", EvdevKeyMapper.normalize("  key_tilde "))
        assertEquals("KEY_LEFTCTRL", EvdevKeyMapper.normalize("key_left_ctrl"))
        assertEquals("BTN_LEFT", EvdevKeyMapper.normalize("mouse_left"))
        assertEquals("KEY_W", EvdevKeyMapper.normalize("key_w"))
    }

    @Test
    fun toShortLabel_formatsDisplayNames() {
        assertEquals("M-L", EvdevKeyMapper.toShortLabel("BTN_LEFT"))
        assertEquals("MW-U", EvdevKeyMapper.toShortLabel("SCROLL_UP"))
        assertEquals("Shift", EvdevKeyMapper.toShortLabel("key_left_shift"))
        assertEquals("Q", EvdevKeyMapper.toShortLabel("KEY_Q"))
    }

    @Test
    fun isShiftKey_matchesLeftAndRightShiftAliases() {
        assertTrue(EvdevKeyMapper.isShiftKey("KEY_LEFTSHIFT"))
        assertTrue(EvdevKeyMapper.isShiftKey("key_right_shift"))
        assertFalse(EvdevKeyMapper.isShiftKey("KEY_LEFTCTRL"))
    }

    @Test
    fun androidKeyCodeToKeyName_mapsStandardKeys() {
        assertEquals("KEY_W", EvdevKeyMapper.androidKeyCodeToKeyName(KeyEvent.KEYCODE_W))
        assertEquals("KEY_SPACE", EvdevKeyMapper.androidKeyCodeToKeyName(KeyEvent.KEYCODE_SPACE))
        assertEquals("KEY_ESC", EvdevKeyMapper.androidKeyCodeToKeyName(KeyEvent.KEYCODE_ESCAPE))
        assertNull(EvdevKeyMapper.androidKeyCodeToKeyName(-1))
    }
}
