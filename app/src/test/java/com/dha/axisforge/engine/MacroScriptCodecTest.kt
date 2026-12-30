package com.dha.axisforge.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroScriptCodecTest {

    @Test
    fun parseAndSerialize_roundTripsAllCommandTypes() {
        val script = """
            # header comment
            loop 0
              tap 100 200 30
              tap 300 400
              swipe 10 20 30 40 120
              sleep 50
              mouse off
              mouse on 15
              swmap 2
              keydown space
              keyup ctrl
            endloop
            onrelease
            mouse switch
            unknown_cmd foo bar
        """.trimIndent()

        val blocks = MacroScriptCodec.parse(script)
        assertEquals(15, blocks.size)
        assertEquals(MacroBlock.Raw("# header comment"), blocks[0])
        assertEquals(MacroBlock.Loop(0), blocks[1])
        assertEquals(MacroBlock.Tap(100, 200, 30), blocks[2])
        assertEquals(MacroBlock.Tap(300, 400, 50), blocks[3])
        assertEquals(MacroBlock.Swipe(10, 20, 30, 40, 120), blocks[4])
        assertEquals(MacroBlock.Sleep(50), blocks[5])
        assertEquals(MacroBlock.Mouse("off", 0), blocks[6])
        assertEquals(MacroBlock.Mouse("on", 15), blocks[7])
        assertEquals(MacroBlock.SwitchMap(2), blocks[8])
        assertEquals(MacroBlock.KeyDown("SPACE"), blocks[9])
        assertEquals(MacroBlock.KeyUp("CTRL"), blocks[10])
        assertTrue(blocks[11] === MacroBlock.EndLoop)
        assertTrue(blocks[12] === MacroBlock.OnRelease)
        assertEquals(MacroBlock.Mouse("switch", 0), blocks[13])

        val serialized = MacroScriptCodec.serialize(blocks)
        val reparsed = MacroScriptCodec.parse(serialized)
        assertEquals(blocks, reparsed)
    }

    @Test
    fun parse_preservesBracketHintPlaceholders() {
        val blocks = MacroScriptCodec.parse("tap [nut ban]\ntap [doi sung] 25")
        assertEquals(2, blocks.size)
        val first = blocks[0] as MacroBlock.Tap
        assertEquals("nut ban", first.hint)
        assertEquals(0, first.x)
        assertEquals(0, first.y)
        assertEquals(50, first.durationMs)

        val second = blocks[1] as MacroBlock.Tap
        assertEquals("doi sung", second.hint)
        assertEquals(25, second.durationMs)

        assertEquals("tap [nut ban]\ntap [doi sung] 25", MacroScriptCodec.serialize(blocks))
    }

    @Test
    fun parse_extraCoordsAndInvalidLines() {
        val blocks = MacroScriptCodec.parse(
            """
            
            tap 10 20 30 40 75
            swipe 1 2 3 4 5 6 90
            tap invalid
            mouse bogus
            sleep -5
            swmap 0
            """.trimIndent()
        )
        val tap = blocks[0] as MacroBlock.Tap
        assertEquals(10, tap.x)
        assertEquals(20, tap.y)
        assertEquals(listOf(30 to 40), tap.extraCoords)
        assertEquals(75, tap.durationMs)

        val swipe = blocks[1] as MacroBlock.Swipe
        assertEquals(listOf(5 to 6), swipe.extraCoords)
        assertEquals(90, swipe.durationMs)

        assertEquals(MacroBlock.Raw("tap invalid"), blocks[2])
        assertEquals(MacroBlock.Raw("mouse bogus"), blocks[3])
        assertEquals(MacroBlock.Sleep(0), blocks[4])
        assertEquals(MacroBlock.SwitchMap(1), blocks[5])
        assertNull((blocks[0] as MacroBlock.Tap).hint)
    }
}
