package com.dha.axisforge.engine

/**
 * Lossless bi-directional parser & serializer between raw macro DSL script text
 * and structured visual [MacroBlock] items for the 2-tab Macro Editor.
 */
sealed class MacroBlock {
    data class Tap(
        var x: Int = 540,
        var y: Int = 540,
        var durationMs: Int = 50,
        val extraCoords: MutableList<Pair<Int, Int>> = mutableListOf(),
        var hint: String? = null
    ) : MacroBlock()

    data class Swipe(
        var x1: Int = 540,
        var y1: Int = 600,
        var x2: Int = 540,
        var y2: Int = 300,
        var durationMs: Int = 80,
        val extraCoords: MutableList<Pair<Int, Int>> = mutableListOf()
    ) : MacroBlock()

    data class Sleep(var ms: Int = 50) : MacroBlock()

    data class Mouse(
        var action: String = "off", // on | off | switch | reset
        var delayMs: Int = 0
    ) : MacroBlock()

    data class SwitchMap(var slot: Int = 1) : MacroBlock()

    data class KeyDown(var key: String = "KEY_SPACE") : MacroBlock()

    data class KeyUp(var key: String = "KEY_SPACE") : MacroBlock()

    data class Loop(var count: Int = 0) : MacroBlock() // 0 = while key held

    object EndLoop : MacroBlock()

    object OnRelease : MacroBlock()

    data class Raw(var line: String) : MacroBlock()
}

object MacroScriptCodec {

    fun parse(script: String): MutableList<MacroBlock> {
        val result = mutableListOf<MacroBlock>()
        script.lines().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach
            if (trimmed.startsWith("#") || trimmed.startsWith("//")) {
                result.add(MacroBlock.Raw(trimmed))
                return@forEach
            }
            val tokens = trimmed.split(Regex("\\s+"))
            val cmd = tokens.firstOrNull()?.lowercase().orEmpty()
            val block: MacroBlock = when (cmd) {
                "tap" -> {
                    val rest = trimmed.substring(3).trim()
                    val bracketMatch = Regex("""^\[([^\]]+)\](?:\s+(\d+))?$""").find(rest)
                    if (bracketMatch != null) {
                        val hintText = bracketMatch.groupValues[1].trim()
                        val dur = bracketMatch.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 50
                        MacroBlock.Tap(0, 0, dur, mutableListOf(), hintText)
                    } else {
                        val nums = tokens.drop(1).mapNotNull { it.toFloatOrNull() }
                        if (nums.size < 2) {
                            MacroBlock.Raw(trimmed)
                        } else {
                            val hasDur = nums.size >= 3 && nums.size % 2 == 1
                            val dur = if (hasDur) nums.last().toInt().coerceAtLeast(1) else 50
                            val coordCount = if (hasDur) nums.size - 1 else nums.size
                            val extra = mutableListOf<Pair<Int, Int>>()
                            var i = 2
                            while (i + 1 < coordCount) {
                                extra.add(nums[i].toInt() to nums[i + 1].toInt())
                                i += 2
                            }
                            MacroBlock.Tap(nums[0].toInt(), nums[1].toInt(), dur, extra, null)
                        }
                    }
                }
                "swipe" -> {
                    val nums = tokens.drop(1).mapNotNull { it.toFloatOrNull() }
                    if (nums.size < 4) {
                        MacroBlock.Raw(trimmed)
                    } else {
                        val hasDur = nums.size >= 5 && nums.size % 2 == 1
                        val dur = if (hasDur) nums.last().toInt().coerceAtLeast(1) else 50
                        val coordCount = if (hasDur) nums.size - 1 else nums.size
                        val extra = mutableListOf<Pair<Int, Int>>()
                        var i = 4
                        while (i + 1 < coordCount) {
                            extra.add(nums[i].toInt() to nums[i + 1].toInt())
                            i += 2
                        }
                        MacroBlock.Swipe(
                            nums[0].toInt(), nums[1].toInt(),
                            nums[2].toInt(), nums[3].toInt(),
                            dur, extra
                        )
                    }
                }
                "sleep" -> {
                    val ms = tokens.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0)
                    if (ms != null) MacroBlock.Sleep(ms) else MacroBlock.Raw(trimmed)
                }
                "mouse" -> {
                    val action = tokens.getOrNull(1)?.lowercase().orEmpty()
                    if (action in setOf("on", "off", "switch", "reset")) {
                        val delay = tokens.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                        MacroBlock.Mouse(action, delay)
                    } else {
                        MacroBlock.Raw(trimmed)
                    }
                }
                "swmap" -> {
                    val slot = tokens.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1)
                    if (slot != null) MacroBlock.SwitchMap(slot) else MacroBlock.Raw(trimmed)
                }
                "keydown" -> {
                    val k = tokens.getOrNull(1)
                    if (!k.isNullOrBlank()) MacroBlock.KeyDown(EvdevKeyMapper.normalize(k)) else MacroBlock.Raw(trimmed)
                }
                "keyup" -> {
                    val k = tokens.getOrNull(1)
                    if (!k.isNullOrBlank()) MacroBlock.KeyUp(EvdevKeyMapper.normalize(k)) else MacroBlock.Raw(trimmed)
                }
                "loop" -> {
                    val count = tokens.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                    MacroBlock.Loop(count)
                }
                "endloop" -> MacroBlock.EndLoop
                "onrelease" -> MacroBlock.OnRelease
                else -> MacroBlock.Raw(trimmed)
            }
            result.add(block)
        }
        return result
    }

    fun serialize(blocks: List<MacroBlock>): String {
        val sb = StringBuilder()
        var indent = 0
        blocks.forEachIndexed { idx, block ->
            if (block is MacroBlock.EndLoop && indent > 0) indent--
            if (block is MacroBlock.OnRelease) indent = 0
            if (idx > 0) sb.append('\n')
            repeat(indent) { sb.append("  ") }
            sb.append(
                when (block) {
                    is MacroBlock.Tap -> buildString {
                        val h = block.hint?.trim()
                        if (!h.isNullOrEmpty() && block.x == 0 && block.y == 0 && block.extraCoords.isEmpty()) {
                            append("tap [$h]")
                        } else {
                            append("tap ${block.x} ${block.y}")
                            block.extraCoords.forEach { (ex, ey) -> append(" $ex $ey") }
                        }
                        if (block.durationMs != 50) append(" ${block.durationMs.coerceAtLeast(1)}")
                    }
                    is MacroBlock.Swipe -> buildString {
                        append("swipe ${block.x1} ${block.y1} ${block.x2} ${block.y2}")
                        block.extraCoords.forEach { (ex, ey) -> append(" $ex $ey") }
                        if (block.durationMs != 50) append(" ${block.durationMs.coerceAtLeast(1)}")
                    }
                    is MacroBlock.Sleep -> "sleep ${block.ms.coerceAtLeast(0)}"
                    is MacroBlock.Mouse -> if (block.delayMs > 0) "mouse ${block.action} ${block.delayMs}" else "mouse ${block.action}"
                    is MacroBlock.SwitchMap -> "swmap ${block.slot.coerceAtLeast(1)}"
                    is MacroBlock.KeyDown -> "keydown ${block.key}"
                    is MacroBlock.KeyUp -> "keyup ${block.key}"
                    is MacroBlock.Loop -> "loop ${block.count.coerceAtLeast(0)}"
                    is MacroBlock.EndLoop -> "endloop"
                    is MacroBlock.OnRelease -> "onrelease"
                    is MacroBlock.Raw -> block.line
                }
            )
            if (block is MacroBlock.Loop) indent++
        }
        return sb.toString()
    }
}
