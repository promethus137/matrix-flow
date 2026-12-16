package com.matrixstudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UltimateEngineTest {

    private val shape = MatrixShape(13)
    private val now = 1_000_000_000L
    private val s = UltimateSettings()

    /** 14:30 on an ordinary afternoon with nothing happening. */
    private fun quiet() = AodInputs(nowMs = now, minuteOfDay = 14 * 60 + 30, hour = 14, minute = 30, second = 0)

    private fun notif(ageMs: Long, active: Boolean = true) =
        NotificationInfo("k", "WhatsApp", null, now - ageMs, active)

    @Test
    fun nothingHappeningShowsNormal() {
        assertEquals(Scene.Normal, UltimateEngine.resolve(quiet(), s))
    }

    @Test
    fun priorityOrderCallThenNotificationThenTimerThenChargingThenMusic() {
        val everything = quiet().copy(
            ringing = true, notification = notif(1000), timerEndMs = now + 60_000, timerTotalMs = 60_000,
            charging = true, pluggedAtMs = now - 1000, musicActive = true, batteryPercent = 5, dnd = true,
        )
        var i = everything
        assertTrue(UltimateEngine.resolve(i, s) is Scene.Call)
        i = i.copy(ringing = false)
        assertTrue(UltimateEngine.resolve(i, s) is Scene.Notification)
        i = i.copy(notification = null)
        assertTrue(UltimateEngine.resolve(i, s) is Scene.Timer)
        i = i.copy(timerEndMs = 0)
        assertEquals(Scene.Dnd, UltimateEngine.resolve(i, s.copy(dndOn = true))) // DND outranks charging/music
        assertTrue(UltimateEngine.resolve(i, s) is Scene.Charging)
        i = i.copy(charging = false)
        assertEquals(Scene.Music, UltimateEngine.resolve(i, s))
        i = i.copy(musicActive = false)
        assertTrue(UltimateEngine.resolve(i, s) is Scene.LowBattery)
        i = i.copy(batteryPercent = 80)
        assertEquals(Scene.Normal, UltimateEngine.resolve(i, s)) // DND is off by default
        assertEquals(Scene.Dnd, UltimateEngine.resolve(i, s.copy(dndOn = true)))
    }

    @Test
    fun dndBeatsChargingMusicAndLowBatteryButNotCallsOrTimers() {
        val dnd = s.copy(dndOn = true)
        val busy = quiet().copy(dnd = true, charging = true, pluggedAtMs = now - 1000, musicActive = true, musicFromMusicApp = true)
        assertEquals(Scene.Dnd, UltimateEngine.resolve(busy, dnd))
        assertEquals(Scene.Dnd, UltimateEngine.resolve(quiet().copy(dnd = true, batteryPercent = 5), dnd))
        assertTrue(UltimateEngine.resolve(busy.copy(ringing = true), dnd) is Scene.Call)
        assertTrue(UltimateEngine.resolve(busy.copy(timerEndMs = now + 60_000, timerTotalMs = 60_000), dnd) is Scene.Timer)
    }

    @Test
    fun switchedOffModulesAreSkipped() {
        val i = quiet().copy(ringing = true, musicActive = true)
        assertEquals(Scene.Music, UltimateEngine.resolve(i, s.copy(callsOn = false)))
        assertEquals(Scene.Normal, UltimateEngine.resolve(i, s.copy(callsOn = false, musicOn = false)))
    }

    @Test
    fun notificationsExpireOrStayUntilDismissed() {
        assertTrue(UltimateEngine.resolve(quiet().copy(notification = notif(9_000)), s) is Scene.Notification)
        assertEquals(Scene.Normal, UltimateEngine.resolve(quiet().copy(notification = notif(11_000)), s))
        val untilRead = s.copy(notificationSeconds = 0)
        assertTrue(UltimateEngine.resolve(quiet().copy(notification = notif(3_600_000)), untilRead) is Scene.Notification)
        assertEquals(Scene.Normal, UltimateEngine.resolve(quiet().copy(notification = notif(5_000, active = false)), untilRead))
    }

    @Test
    fun timerCountsDownThenFlashesThenGoesAway() {
        val t = quiet().copy(timerEndMs = now + 30_000, timerTotalMs = 60_000)
        assertEquals(Scene.Timer(30_000, 60_000), UltimateEngine.resolve(t, s))
        assertEquals(Scene.TimerDone, UltimateEngine.resolve(t.copy(timerEndMs = now - 2_000), s))
        assertEquals(Scene.Normal, UltimateEngine.resolve(t.copy(timerEndMs = now - 20_000), s))
    }

    @Test
    fun chargingOnPlugShowsOnlyBriefly() {
        val plugged = quiet().copy(charging = true, batteryPercent = 40)
        val onPlug = s.copy(chargingMode = ChargingMode.ON_PLUG)
        assertTrue(UltimateEngine.resolve(plugged.copy(pluggedAtMs = now - 3_000), onPlug) is Scene.Charging)
        assertEquals(Scene.Normal, UltimateEngine.resolve(plugged.copy(pluggedAtMs = now - 30_000), onPlug))
        // The default is now "While charging": shown the whole time the cable is in.
        assertTrue(UltimateEngine.resolve(plugged.copy(pluggedAtMs = now - 30_000), s) is Scene.Charging)
        assertTrue(UltimateEngine.resolve(plugged, s.copy(chargingMode = ChargingMode.WHILE_CHARGING)) is Scene.Charging)
    }

    @Test
    fun lowBatteryNotShownWhileCharging() {
        val low = quiet().copy(batteryPercent = 8, charging = true, pluggedAtMs = now - 60_000)
        assertEquals(Scene.Normal, UltimateEngine.resolve(low, s.copy(chargingMode = ChargingMode.ON_PLUG)))
        assertEquals(Scene.Charging(8), UltimateEngine.resolve(low, s)) // charging, not "low battery"
    }

    @Test
    fun nightScheduleCrossesMidnightAndCanLetCallsThrough() {
        val night = s.copy(nightOn = true, nightStart = 23 * 60, nightEnd = 7 * 60, nightMode = NightMode.OFF)
        val at2am = quiet().copy(minuteOfDay = 2 * 60, hour = 2)
        assertEquals(Scene.Blank, UltimateEngine.resolve(at2am, night))
        assertTrue(UltimateEngine.resolve(at2am.copy(ringing = true), night) is Scene.Call)
        assertEquals(Scene.Blank, UltimateEngine.resolve(at2am.copy(ringing = true), night.copy(nightAllowCalls = false)))
        assertEquals(Scene.Normal, UltimateEngine.resolve(quiet(), night)) // 14:30 is daytime
        val dim = night.copy(nightMode = NightMode.DIM, brightness = 80)
        assertEquals(Scene.Normal, UltimateEngine.resolve(at2am, dim))
        assertEquals(0.2f, UltimateEngine.brightness(at2am, dim), 0.001f)
        assertEquals(0.8f, UltimateEngine.brightness(quiet(), dim), 0.001f)
    }

    // ------------------------------------------------------------------ renderers

    private fun insideCircle(frame: IntArray) = frame.indices.none { !shape.mask[it] && frame[it] > 0 }

    @Test
    fun edgeRingGoesAllTheWayRound() {
        val edge = SceneRenderer.edgeIndices(shape)
        assertTrue(edge.size in 30..40)
        // Starts at the top middle.
        assertEquals(0, edge.first() / 13)
    }

    @Test
    fun chargingLiquidMatchesThePercentage() {
        // Redesign: the circle fills with "liquid" up to the battery level.
        fun litRows(f: IntArray) = (0 until 13).filter { y -> (0 until 13).any { x -> x !in 4..8 && f[y * 13 + x] > 50 } }
        val quarter = SceneRenderer.charging(25, 0, shape)
        val full = SceneRenderer.charging(100, 0, shape)
        assertTrue("25% fills only the bottom", litRows(quarter).all { it >= 8 })
        assertTrue("100% fills the top too", 2 in litRows(full))
        assertTrue(insideCircle(quarter) && insideCircle(full))
        // The bolt is always visible: cut out of the liquid, or bright above it.
        assertEquals(255, full[4 * 13 + 6])
    }

    @Test
    fun inCallShowsElapsedTimeAndRingingShowsTheReceiver() {
        val ringing = SceneRenderer.call(true, 0, shape)
        assertTrue(ringing.count { it == 255 } >= 20) // receiver
        val talking = SceneRenderer.call(false, 0, shape, elapsedMs = 125_000)
        val zero = SceneRenderer.call(false, 0, shape, elapsedMs = 5_000)
        assertTrue(!talking.contentEquals(zero)) // 02:05 vs 00:05
        assertTrue(insideCircle(ringing) && insideCircle(talking))
    }

    @Test
    fun nothingsGlyphTimerMakesMatrixFlowStepAside() {
        val running = quiet().copy(systemTimerRunning = true, musicActive = true)
        assertEquals(Scene.SystemTimer, UltimateEngine.resolve(running, s.copy(timerStyle = TimerStyle.SYSTEM)))
        // With one of Matrix Flow's own timer looks, the system timer is ignored.
        assertEquals(Scene.Music, UltimateEngine.resolve(running, s.copy(timerStyle = TimerStyle.DIGITS)))
        // A call still wins.
        assertTrue(UltimateEngine.resolve(running.copy(ringing = true), s) is Scene.Call)
    }

    @Test
    fun everyStyleDrawsInsideTheCircle() {
        val note = NotificationInfo("k", "Mail", null, 0)
        val frames = CallStyle.entries.flatMap { st -> (0..20 step 3).map { SceneRenderer.call(st, true, it, shape) } } +
            NotificationStyle.entries.flatMap { st -> (0..3000L step 300).map { SceneRenderer.notification(note, it, shape, st) } } +
            TimerStyle.entries.flatMap { st -> (0..300_000L step 37_000).map { SceneRenderer.timer(it, 300_000, st, shape) } } +
            ChargingStyle.entries.flatMap { st -> (0..100 step 25).map { SceneRenderer.charging(it, it, shape, st) } } +
            LowBatteryStyle.entries.flatMap { st -> (0..12 step 3).map { SceneRenderer.lowBattery(7, it, shape, st) } } +
            DndStyle.entries.flatMap { st -> (0..30 step 5).map { SceneRenderer.dnd(it, shape, st, 22, 5) } } +
            ClockStyle.entries.map { st -> SceneRenderer.clock(st, 9, 41, 30, shape) } +
            VisualizerStyle.entries.map { st -> VisualizerRenderer.render(st, VisualizerRenderer.demoLevels(13, 5), shape, null, 5) }
        frames.forEach { f ->
            assertEquals(shape.count, f.size)
            assertTrue(insideCircle(f))
            assertTrue(f.all { it in 0..255 })
        }
        // Each style (except "Matrix off") lights something.
        assertTrue(CallStyle.entries.all { st -> SceneRenderer.call(st, true, 3, shape).any { it > 0 } })
        assertTrue(DndStyle.entries.filter { it != DndStyle.OFF }.all { st -> SceneRenderer.dnd(3, shape, st, 22, 5).any { it > 0 } })
        assertTrue(SceneRenderer.dnd(3, shape, DndStyle.OFF).all { it == 0 })
    }

    @Test
    fun engineReportsHowLongTheCallHasLasted() {
        val i = quiet().copy(inCall = true, callStartMs = now - 65_000)
        assertEquals(Scene.Call(ringing = false, elapsedMs = 65_000), UltimateEngine.resolve(i, s))
    }

    @Test
    fun everyClockStyleDrawsSomethingInsideTheCircle() {
        for (c in ClockStyle.entries) {
            val f = SceneRenderer.clock(c, 10, 42, 30, shape)
            assertTrue(c.name, f.count { it > 0 } >= 5)
            assertTrue(c.name, insideCircle(f))
        }
    }

    @Test
    fun binaryClockShowsTheRightBits() {
        // 10 = 01010 (two bright hour dots ×2 rows), 42 = 101010 (three bright minute dots ×2 rows).
        val f = SceneRenderer.clock(ClockStyle.BINARY, 10, 42, 0, shape)
        assertEquals((2 + 3) * 2, f.count { it == 255 })
    }

    @Test
    fun timerShowsMinutesAndSecondsAndNotificationFallsBackToALetter() {
        val t = SceneRenderer.timer(125_000, 300_000, TimerStyle.DIGITS, shape)
        assertTrue(insideCircle(t) && t.count { it > 0 } > 20)
        val n = SceneRenderer.notification(NotificationInfo("k", "WhatsApp", null, 0), 10_000, shape)
        assertTrue(n.count { it > 0 } > 10) // big "W"
    }

    @Test
    fun scrollTextMovesAcross() {
        val a = SceneRenderer.scrollText("HELLO", 3, shape)
        val b = SceneRenderer.scrollText("HELLO", 8, shape)
        assertTrue(!a.contentEquals(b))
        assertTrue(insideCircle(a))
    }
}
