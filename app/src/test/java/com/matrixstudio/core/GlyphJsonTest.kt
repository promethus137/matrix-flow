package com.matrixstudio.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GlyphJsonTest {

    private val shape = MatrixShape(13)

    private fun led(file: GlyphFile): LedFrames = (file as? GlyphFile.Led)?.frames ?: error("expected LED frames")

    /** 137 values in Glyph Matrix Editor order (row by row, real LEDs only). */
    private fun gmeFrame(value: (Int) -> Int) = (0 until 137).joinToString(",") { value(it).toString() }

    @Test
    fun layoutsMatchTheRealHardwareAndOurMask() {
        assertEquals(137, GlyphLayouts.PHONE_4A_PRO.ledCount)
        assertEquals(489, GlyphLayouts.PHONE_3.ledCount)
        // The round mask confirmed on the phone in test T4 is exactly the Glyph Matrix Editor layout.
        for (layout in GlyphLayouts.all) {
            val mask = MatrixShape(layout.size).mask
            val fromLayout = layout.toGrid(IntArray(layout.ledCount) { 1 })
            for (i in mask.indices) assertEquals("${layout.name} cell $i", mask[i], fromLayout[i] == 1)
        }
    }

    @Test
    fun readsGlyphMatrixEditorDataJson() {
        val json = """{"v":4,"frames":[{"d":120,"p":[${gmeFrame { 255 }}]},{"d":80,"p":[${gmeFrame { if (it == 0) 128 else 0 }}]}]}"""
        val f = led(GlyphJson.parse(json))
        assertEquals(13, f.size)
        assertEquals(2, f.frames.size)
        assertArrayEquals(intArrayOf(120, 80), f.delaysMs)
        assertTrue(f.source.contains("Phone (4a) Pro"))
        // LED 0 is the first LED of row 0, which is centred: column 4.
        assertEquals(128, f.frames[1][4])
        assertEquals(0, f.frames[1][0]) // corner is not an LED
        assertEquals(255, f.frames[0][6 * 13 + 6])
    }

    /** The user's real file from Glyph Museum (app.glyphmuseum.com), which the Phase 1 build rejected. */
    @Test
    fun readsTheRealGlyphMuseumSpiderManFile() {
        // Someone else's design: kept only on the developer's machine (not in the repository).
        val res = javaClass.classLoader!!.getResource("spider_man_4a_glyph_museum.json")
        org.junit.Assume.assumeTrue("local Glyph Museum sample not present", res != null)
        val text = res!!.readText()
        val f = led(GlyphJson.parse(text))
        assertEquals(13, f.size)
        assertEquals(1, f.frames.size)
        assertEquals("Spider-Man 4a", f.name)
        assertEquals("Glyph Museum · Phone (4a) Pro · by kitcorsiga", f.source)

        val (frames, _) = LedPipeline.render(f, ConvertOptions(), shape)
        val frame = frames[0]
        // First LED of the file (row 0, column 4) is 100; row 0 = 100,100,44,100,100.
        assertEquals(100, frame[4])
        assertEquals(44, frame[6])
        // Every one of the 137 real LEDs comes from the file; nothing outside the circle is lit.
        assertEquals(137, shape.litIndices.size)
        for (i in frame.indices) if (!shape.mask[i]) assertEquals(0, frame[i])
        // The eyes are full white (255) somewhere in the middle rows.
        assertTrue(frame.count { it == 255 } >= 20)
        // Round trip: back to the file's LED list exactly.
        val values = text.substringAfter("\"p\":[").substringBefore("]").split(",").map { it.trim().toInt() }
        assertArrayEquals(values.toIntArray(), GlyphLayouts.PHONE_4A_PRO.fromGrid(frame))
    }

    @Test
    fun readsJsonPastedAsAQuotedString() {
        val inner = """{"v":4,"frames":[{"p":[${gmeFrame { 7 }}]}]}"""
        val quoted = "\"" + inner.replace("\"", "\\\"") + "\""
        assertEquals(7, led(GlyphJson.parse(quoted)).frames[0][6 * 13 + 6])
    }

    @Test
    fun readsPixelDataTextAndJavaScriptArray() {
        val pixelData = led(GlyphJson.parse(gmeFrame { 200 }))
        assertEquals(200, pixelData.frames[0][6 * 13 + 6])

        val js = "const pixelData = [${(0 until 169).joinToString(", ") { if (it == 84) "99" else "0" }}];"
        assertEquals(99, led(GlyphJson.parse(js)).frames[0][84])
    }

    @Test
    fun readsGenericFrameListsAndRescalesRanges() {
        val arrays = "[[${(0 until 169).joinToString(",") { "4095" }}],[${(0 until 169).joinToString(",") { "0" }}]]"
        val a = led(GlyphJson.parse(arrays))
        assertEquals(2, a.frames.size)
        assertEquals(255, a.frames[0][84]) // 0..4095 → 0..255

        val objects = """{"fps":20,"frames":[{"pixels":[${(0 until 137).joinToString(",") { "0.5" }}]}]}"""
        val b = led(GlyphJson.parse(objects))
        assertEquals(128, b.frames[0][84]) // 0..1 → 0..255
        assertEquals(50, b.delaysMs[0])     // 20 fps
    }

    @Test
    fun readsPhone3FilesAndScalesThemDown() {
        val json = """{"v":1,"frames":[{"p":[${(0 until 489).joinToString(",") { "255" }}]}]}"""
        val f = led(GlyphJson.parse(json))
        assertEquals(25, f.size)
        val (frames, _) = LedPipeline.render(f, ConvertOptions(), shape)
        assertEquals(255, frames[0][6 * 13 + 6])
        assertEquals(0, frames[0][0])
    }

    @Test
    fun detectsLottie() {
        val lottie = """{"v":"5.7.4","fr":10,"ip":0,"op":2,"w":700,"h":700,"assets":[],"layers":[]}"""
        assertTrue(GlyphJson.parse(lottie) is GlyphFile.Lottie)
        assertEquals(13, LottieLedGrid.forCanvas(700, 700)?.size)
        assertEquals(25, LottieLedGrid.forCanvas(1412, 1412)?.size)
    }

    @Test
    fun explainsWrongLedCounts() {
        try {
            GlyphJson.parse("[1,2,3]")
            fail("should reject")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("137"))
        }
    }

    @Test
    fun smoothMotionAddsFadesButKeepsTotalTime() {
        val a = IntArray(4) { 0 }
        val b = IntArray(4) { 200 }
        val (frames, delays) = Motion.blend(listOf(a, b), intArrayOf(200, 200), factor = 4)
        assertEquals(400, delays.sum())
        assertTrue(frames.size > 2)
        assertTrue(delays.all { it >= MatrixConverter.MIN_DELAY_MS })
        // An in-between frame sits between the two levels.
        assertTrue(frames.any { f -> f[0] in 1..199 })
    }

    @Test
    fun smoothMotionOffChangesNothing() {
        val frames = listOf(IntArray(4) { 0 }, IntArray(4) { 9 })
        val (f, d) = Motion.blend(frames, intArrayOf(100, 100), factor = 1)
        assertEquals(2, f.size)
        assertArrayEquals(intArrayOf(100, 100), d)
    }

    @Test
    fun ledBrightnessScalesAndClamps() {
        val f = LedFrames(13, listOf(IntArray(169) { 200 }), intArrayOf(100), "test")
        val (brighter, _) = LedPipeline.render(f, ConvertOptions(brightness = 50), shape)
        assertEquals(255, brighter[0][84])
        val (dimmer, _) = LedPipeline.render(f, ConvertOptions(brightness = -50), shape)
        assertEquals(100, dimmer[0][84])
    }
}
