package org.retrolauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class LogicTest {
    private val apps = listOf("Alarm", "Calculator", "Calendar", "Camera", "Google Calendar", "Scan", "Voice Recorder")

    @Test fun stripAroundCamera() {
        val loose = List(4) { false }
        assertEquals(0, Logic.splitStrip(List(4) { 10 }, loose, 0, 40))
        assertEquals(2, Logic.splitStrip(List(4) { 10 }, loose, 20, 25))
        assertNull(Logic.splitStrip(List(4) { 10 }, loose, 15, 25))
        assertEquals(3, Logic.splitStrip(List(4) { 10 }, listOf(false, false, true, false), 30, 25))
    }

    @Test fun signalShapes() {
        val full = floatArrayOf(0f, 1f, 1f, 1f)
        val none = Logic.signalArt(full, floatArrayOf(0f, .3f, .3f, .3f), 2)
        val some = Logic.signalArt(full, floatArrayOf(0f, .3f, 1f, .3f), 2)
        assertEquals(listOf(".o", "#o"), some.toList())
        assertEquals(true, Logic.signalReads(listOf(none, some)))
        assertEquals(false, Logic.signalReads(listOf(some, some)))
    }

    @Test fun networkTrouble() {
        assertEquals(true, Logic.mobileTrouble(dataOff = true, inUse = false, works = true))
        assertEquals(true, Logic.mobileTrouble(dataOff = false, inUse = true, works = false))
        assertEquals(false, Logic.mobileTrouble(dataOff = false, inUse = false, works = false)) // on Wi-Fi
        assertEquals(false, Logic.mobileTrouble(dataOff = false, inUse = true, works = true))
    }

    @Test fun topBarChoice() {
        assertEquals(false, Logic.phonesBar("auto", known = true))
        assertEquals(true, Logic.phonesBar("auto", known = false))
        assertEquals(true, Logic.phonesBar(null, known = false))
        assertEquals(false, Logic.phonesBar("pixo", known = false))
        assertEquals(true, Logic.phonesBar("phone", known = true))
    }

    @Test fun roomForTheMark() {
        assertEquals(false, Logic.cutForMark(Mark.NONE, 10, 8, 11))
        assertEquals(true, Logic.cutForMark(Mark.BANG, 7, 3, 11))
        assertEquals(false, Logic.cutForMark(Mark.BANG, 6, 8, 11))
        assertEquals(false, Logic.cutForMark(Mark.CROSS, 9, 4, 11))
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(-95, -80, -70, -60, -50).map { Logic.wifiLevel5(it) })
    }

    @Test fun handsOfTheClock() {
        assertEquals(Pair(0.0, 0.0), Logic.clockHands(0, 0))
        assertEquals(Pair(105.0, 180.0), Logic.clockHands(15, 30))
        assertEquals(Pair(359.5, 354.0), Logic.clockHands(23, 59))
    }

    @Test fun networkNames() {
        assertEquals("LTE", Logic.networkLabel(13, 0))
        assertEquals("LTE+", Logic.networkLabel(13, 1))
        assertEquals("5G", Logic.networkLabel(13, 3))
        assertEquals("H+", Logic.networkLabel(15, 0))
        assertEquals("", Logic.networkLabel(0, 0))
    }

    @Test fun emptyQueryKeepsEverything() {
        assertEquals(apps, Logic.search(apps, "  ") { it })
    }

    @Test fun startOfNameComesFirstThenWordsThenContains() {
        assertEquals(
            listOf("Calculator", "Calendar", "Camera", "Google Calendar", "Scan"),
            Logic.search(apps, "ca") { it },
        )
    }

    @Test fun searchIgnoresCase() {
        assertEquals(listOf("Voice Recorder"), Logic.search(apps, "RECORD") { it })
    }

    @Test fun noMatchGivesEmptyList() {
        assertEquals(emptyList<String>(), Logic.search(apps, "zz") { it })
    }

    @Test fun sections() {
        assertEquals('C', Logic.section("camera"))
        assertEquals('#', Logic.section("2048"))
        assertEquals('#', Logic.section(""))
    }

    @Test fun iconFromRoleBeatsName() {
        assertEquals("phone", Logic.iconKind("Contacts", "com.example.dial", mapOf("com.example.dial" to "phone")))
    }

    @Test fun iconFromName() {
        assertEquals("gallery", Logic.iconKind("Photos", "a.b", emptyMap()))
        assertEquals("notes", Logic.iconKind("Keep Notes", "a.b", emptyMap()))
        assertNull(Logic.iconKind("Bank", "a.b", emptyMap()))
    }

    @Test fun everyIconIsARectangle() {
        for (name in Icons.names) {
            val rows = Icons.rows(name)!!
            assertEquals(name, 1, rows.map { it.length }.toSet().size)
        }
    }

    @Test fun weatherIconsHaveBothFrames() {
        for (sky in listOf("clear", "partly", "cloudy", "fog", "drizzle", "rain", "heavy", "showers", "sleet", "snow", "storm", "hail")) {
            for (day in listOf(true, false)) {
                val icon = Logic.skyIcon(sky, day)
                val reel = Icons.reel(icon)
                assertEquals("$icon moves", true, reel.map { it.joinToString() }.toSet().size > 1)
                for (f in reel) assertEquals(icon, setOf(24), f.map { it.length }.toSet() + f.size)
            }
        }
    }

    @Test fun skyFromCode() {
        assertEquals("clear", Logic.sky(0))
        assertEquals("rain", Logic.sky(63))
        assertEquals("storm", Logic.sky(95))
        assertEquals("hail", Logic.sky(99))
        assertEquals("heavy", Logic.sky(65))
        assertEquals("heavy", Logic.sky(82))
        assertEquals("sleet", Logic.sky(66))
        assertEquals("snow", Logic.sky(86))
        assertEquals("cloudy", Logic.sky(1234))
    }

    @Test fun durations() {
        assertEquals("14m", Logic.duration(14))
        assertEquals("2h 05m", Logic.duration(125))
    }

    private val hour = 60 * 60 * 1000L
    private val midnight = 1000 * 24 * hour
    private val longAgo = midnight - 90 * hour

    @Test fun stepsAcrossDayAndRestart() {
        fun next(s: Logic.StepState?, day: Int, count: Long, boot: Int, now: Long, bootAt: Long = longAgo) =
            Logic.steps(s, day, count, boot, now, midnight + (day - 1) * 24 * hour, bootAt)
        var s = next(null, 1, 1000, 5, midnight + 8 * hour)
        assertEquals(0, s.today())
        s = next(s, 1, 1500, 5, midnight + 9 * hour)
        assertEquals(500, s.today())
        assertEquals(500, next(s, 1, 1200, 5, midnight + 9 * hour).today()) // an old value the sensor had kept
        val restarted = next(s, 1, 40, 6, midnight + 10 * hour, midnight + 9 * hour + 1000)
        assertEquals(540, restarted.today())
        // More steps since the restart than before it: only the restart count shows it.
        assertEquals(500 + 2000, next(s, 1, 2000, 6, midnight + 12 * hour, midnight + 9 * hour + 1000).today())
        // Next morning: last seen at 9 in the morning, so nobody knows whose steps the 700 are.
        assertEquals(0, next(s, 2, 2200, 5, midnight + 31 * hour).today())
        // Last seen at 11 PM: they are today's.
        val evening = next(s, 1, 1600, 5, midnight + 23 * hour)
        assertEquals(700, next(evening, 2, 2300, 5, midnight + 31 * hour).today())
        // Restarted this morning: everything since then is today's.
        assertEquals(300, next(evening, 2, 300, 6, midnight + 32 * hour, midnight + 31 * hour).today())
        assertEquals(300, next(null, 2, 300, 6, midnight + 32 * hour, midnight + 31 * hour).today())
        // Without a restart count, as saved by older versions, a smaller number still means a restart.
        assertEquals(540, next(Logic.StepState.read("1|1000|0|1500"), 1, 40, 6, midnight + 10 * hour, midnight + 9 * hour).today())
    }

    @Test fun stepsStayAfterRestart() {
        val saved = Logic.StepState(7, 1000, 0, 1500, 5, midnight + 9 * hour).save()
        assertEquals(500, Logic.stepsBefore(saved, 7)) // the sensor has not said anything yet
        assertEquals(null, Logic.stepsBefore(saved, 8))
        assertEquals(null, Logic.stepsBefore(null, 7))
        val first = Logic.steps(Logic.StepState.read(saved), 7, 40, 6, midnight + 10 * hour, midnight, midnight + 9 * hour + 1000)
        assertEquals(540, first.today())
        val shown = Logic.DayCount()
        shown.sensor(7, 500, 0, alone = true, first = false)
        assertEquals(500, shown.shown)
        shown.sensor(7, 540, 1000, alone = true, first = false)
        assertEquals(540, shown.shown)
    }

    @Test fun savedStepsAreRead() {
        val s = Logic.StepState(3, 10, 20, 30, 4, 50)
        assertEquals(s.save(), Logic.StepState.read(s.save())!!.save())
        assertEquals("1|2|3|4|-1|0", Logic.StepState.read("1|2|3|4")!!.save())
        for (bad in listOf(null, "", "1|2", "a|b|c|d")) assertEquals(null, Logic.StepState.read(bad))
    }

    @Test fun healthConnectAndSensorAreNotAddedUp() {
        val d = Logic.DayCount()
        d.sensor(1, 100, 1000, false, false)
        assertEquals(null, d.shown) // waits for Health Connect
        d.health(1, 3000, 1000, false)
        assertEquals(3000, d.shown)
        d.sensor(1, 120, 2000, false, false)
        assertEquals(3020, d.shown)
        d.health(1, 3010, 60_000, false) // a little behind: keep the higher number
        assertEquals(3020, d.shown)
        d.health(1, 3025, 90_000, false)
        assertEquals(3025, d.shown)
        d.health(1, 3015, 200_000, false) // nobody walked for a while: Health Connect is right
        assertEquals(3015, d.shown)
        d.health(2, 5, 300_000, false)
        assertEquals(5, d.shown)
        // The first day Health Connect starts in the middle, in either order.
        val first = Logic.DayCount()
        first.sensor(1, 800, 0, false, true)
        first.health(1, 3, 0, true)
        assertEquals(800, first.shown)
        val other = Logic.DayCount()
        other.health(1, 3, 0, true)
        other.sensor(1, 800, 0, false, true)
        assertEquals(800, other.shown)
        val alone = Logic.DayCount()
        alone.sensor(1, 70, 0, true, false)
        assertEquals(70, alone.shown)
    }

    @Test fun shakenStepsDoNotCount() {
        val d = Logic.DayCount()
        d.sensor(1, 100, 0, false, false)
        d.health(1, 3000, 0, false)
        d.sensor(1, 130, 1000, false, false, 30) // thirty steps, all shaken
        assertEquals(3000, d.shown)
        d.sensor(1, 140, 2000, false, false, 30) // ten real ones
        assertEquals(3010, d.shown)
        d.health(1, 3000, 60_000, false) // has not heard of any of them yet
        assertEquals(3010, d.shown)
        d.health(1, 3040, 200_000, false) // has all forty
        assertEquals(3010, d.shown)
        val alone = Logic.DayCount()
        alone.sensor(1, 70, 0, true, false, 20)
        assertEquals(50, alone.shown)
    }

    @Test fun shakingIsStrongerThanWalking() {
        fun moved(strength: Double) = Logic.Shake().also { s -> for (i in 0 until 250) s.add(i * 40L, 9.81 + strength * Math.sin(i * .5)) }
        assertEquals(false, moved(.1).shaken(0, 10_000)) // on a table
        assertEquals(false, moved(4.0).shaken(0, 10_000)) // a walk
        assertEquals(false, moved(11.0).shaken(0, 10_000)) // a run
        assertEquals(true, moved(20.0).shaken(0, 10_000))
        assertEquals(false, moved(20.0).shaken(50_000, 60_000)) // nothing known about that time
        assertEquals(false, Logic.Shake().shaken(0, 1000))
    }

    @Test fun walkingStartsAndStops() {
        val w = Logic.Walk()
        for (t in listOf(0L, 600L, 1200L)) w.step(t, t)
        assertEquals(false, w.walking(1200)) // three steps can be a phone picked up
        w.step(1800, 1900)
        assertEquals(true, w.walking(1900))
        assertEquals(true, w.walking(4700))
        assertEquals(false, w.walking(4900))
        for (t in listOf(10_000L, 13_000L, 16_000L, 19_000L, 22_000L)) w.step(t, t) // too slow for a walk
        assertEquals(false, w.walking(22_000))
        for (t in 30_000L..34_000L step 500) w.step(t, 60_000) // an old walk, reported late
        assertEquals(false, w.walking(60_000))
        val slow = Logic.Walk(10_000, 10_000)
        slow.step(0, 0, 9)
        assertEquals(true, slow.walking(9000))
        assertEquals(false, slow.walking(11_000))
    }

    @Test fun presetsListEveryBlockOnce() {
        for (layout in listOf("list", "dashboard", "calendar")) {
            assertEquals(Logic.BLOCKS.sorted(), Logic.presetBlocks(layout).map { it.first }.sorted())
        }
        assertEquals(listOf("clock", "weather", "info", "music", "alerts", "apps"), Logic.presetBlocks("list").filter { it.second }.map { it.first })
    }

    @Test fun savedBlocksSurviveRoundTripAndBadInput() {
        val list = Logic.move(Logic.presetBlocks("dashboard"), 1, 3)
        assertEquals(list, Logic.parseBlocks(Logic.formatBlocks(list), "dashboard"))
        val odd = Logic.parseBlocks("steps:1,bogus:1,steps:0,clock:0", "dashboard")
        assertEquals(Logic.BLOCKS.size, odd.size)
        assertEquals("steps" to true, odd[0])
        assertEquals("clock" to false, odd[1])
    }

    @Test fun moveKeepsEverything() {
        assertEquals(listOf(2, 3, 1, 4), Logic.move(listOf(1, 2, 3, 4), 0, 2))
        assertEquals(listOf(1, 2, 3, 4), Logic.move(listOf(1, 2, 3, 4), 0, 9))
    }

    @Test fun clockDigits() {
        assertEquals("!9:41", Logic.clockDigits(21, 41, false))
        assertEquals("12:05", Logic.clockDigits(0, 5, false))
        assertEquals("12:00", Logic.clockDigits(12, 0, false))
        assertEquals("09:41", Logic.clockDigits(9, 41, true))
        assertEquals("21:41", Logic.clockDigits(21, 41, true))
    }

    @Test fun tasksAreCleanedAndKept() {
        assertEquals("Buy milk", Logic.cleanTask("  \n Buy   milk \nsecond line"))
        assertEquals(null, Logic.cleanTask("  \n "))
        assertEquals(Logic.TASK_LENGTH, Logic.cleanTask("x".repeat(500))!!.length)
        var list = Logic.addTask(emptyList(), "One")
        list = Logic.addTask(list, "Two")
        list = Logic.addTask(list, null)
        assertEquals(2, list.size)
        val back = Logic.parseTasks(Logic.formatTasks(list + Logic.Task("Done one", true)))
        assertEquals(listOf("One", "Two", "Done one"), back.map { it.text })
        assertEquals(listOf(false, false, true), back.map { it.done })
        repeat(100) { list = Logic.addTask(list, "t$it") }
        assertEquals(Logic.MAX_TASKS, list.size)
        assertEquals(0, Logic.parseTasks("garbage\nx").size)
    }

    @Test fun coldDryWeatherShowsSnowflake() {
        assertEquals("cold", Logic.skyIcon("clear", true, 2))
        assertEquals("sun", Logic.skyIcon("clear", true, 20))
        assertEquals("rain", Logic.skyIcon("rain", true, 2))
        for (n in listOf("cold1", "cold2")) assertEquals(12, Icons.rows(n)!!.size)
        for (n in listOf("cold1", "cold2")) for (r in Icons.rows(n)!!) assertEquals(12, r.length)
    }

    @Test fun badgesCountWaitingNotifications() {
        val seen = listOf("a" to false, "a" to false, "a" to true, "b" to true, "me" to false, "c" to false)
        assertEquals(mapOf("a" to 2, "c" to 1), Logic.countBadges(seen, "me"))
        assertEquals("", Logic.badgeText(0))
        assertEquals("3", Logic.badgeText(3))
        assertEquals("9+", Logic.badgeText(42))
    }

    @Test fun equaliserStaysInRangeAndMoves() {
        val frames = (0 until 24).map { phase -> (0 until Logic.EQ_BARS).map { Logic.eqHeight(it, phase) } }
        for (f in frames) for (h in f) assertEquals(true, h in 1..Logic.EQ_SEGMENTS)
        assertEquals(true, frames.toSet().size > 6)
        for (n in listOf("play", "pause", "next", "prev", "close")) {
            assertEquals(12, Icons.rows(n)!!.size)
            for (r in Icons.rows(n)!!) assertEquals(n, 12, r.length)
        }
    }

    @Test fun positionsAreRoundedToAboutAKilometre() {
        assertEquals(23.81, Logic.roundCoord(23.810331), 0.0)
        assertEquals(-0.13, Logic.roundCoord(-0.127758), 0.0)
    }

    @Test fun appIconsBecomePixelDrawings() {
        val n = 6
        // A one-colour shape becomes a silhouette; a nearly empty or nearly full one gives nothing.
        val cover = FloatArray(36) { if (it % 6 in 2..3 && it / 6 in 1..4) 1f else 0f }
        assertEquals(listOf("......", "..##..", "..##..", "..##..", "..##..", "......"), Logic.pixelShape(cover, n)!!.toList())
        assertEquals(null, Logic.pixelShape(FloatArray(36), n))
        assertEquals(null, Logic.pixelShape(FloatArray(36) { 1f }, n))
        // A picture gets a dark outline and three tones inside, by brightness.
        val lum = FloatArray(36) { (it % 6) / 5f }
        val pic = Logic.pixelPicture(lum, FloatArray(36) { 1f }, n)!!
        assertEquals("######", pic[0])
        assertEquals('#', pic[2][0])
        assertEquals('#', pic[2][5])
        assertEquals('d', pic[2][1])
        assertEquals('b', pic[2][4])
        assertEquals(true, pic[2].contains('+'))
        // One flat colour gives nothing (the letter tile is used).
        assertEquals(null, Logic.pixelPicture(FloatArray(36) { .5f }, FloatArray(36) { 1f }, n))
        assertEquals(null, Logic.pixelPicture(FloatArray(36) { .5f }, FloatArray(36), n))
    }

    @Test fun twoToneIconsHaveNoGrey() {
        val lum = FloatArray(36) { (it % 6) / 5f }
        val pic = Logic.pixelPicture(lum, FloatArray(36) { 1f }, 6, grey = false)!!
        assertEquals(false, pic.any { it.contains('+') })
        assertEquals("#d", pic[2].substring(0, 2))
        assertEquals('b', pic[2][4])
    }

    @Test fun savedIconsSurviveRoundTripAndBadInput() {
        val art = listOf(arrayOf("..#", ".##"), arrayOf("+.#", "###"))
        assertEquals(art.map { it.toList() }, Logic.unpackArt(Logic.packArt(art))!!.map { it.toList() })
        assertNull(Logic.unpackArt(Logic.packArt(null)))
        assertEquals("My App 2", Logic.unpackName(Logic.packName("a1", "My App 2"), "a1"))
        for (old in listOf(null, "", "a1 ", "a12 Clock", "b1 Clock")) assertNull(old, Logic.unpackName(old, "a1"))
        val icon = Logic.unpackIcon(Logic.packIcon(Logic.SavedIcon("a1", "shape", arrayOf("#.", "+#"))), 2)!!
        assertEquals("a1", icon.stamp)
        assertEquals("shape", icon.style)
        assertEquals(listOf("#.", "+#"), icon.rows!!.toList())
        val none = Logic.unpackIcon(Logic.packIcon(Logic.SavedIcon("a1", "auto", null)), 2)!!
        assertNull(none.rows)
        for (bad in listOf(null, "", "a1", "a1 auto", " auto -", "a1 odd -", "a1 auto #.", "a1 auto #./#", "a1 auto #./#x", "a1 auto #./## more"))
            assertNull(bad, Logic.unpackIcon(bad, 2))
    }

    @Test fun iconStylesSurviveRoundTripAndBadInput() {
        val styles = mapOf("a.b/.Main" to "letter", "c.d/.Main#10" to "shape")
        assertEquals(styles, Logic.parseStyles(Logic.formatStyles(styles)))
        assertEquals(emptyMap<String, String>(), Logic.parseStyles(null))
        assertEquals(mapOf("a.c/.Main" to "auto"), Logic.parseStyles("odd a.b/.Main\nauto a.c/.Main\nshape\n"))
    }

    @Test fun aBoxWithNothingInItIsNoPicture() {
        val n = 12
        val solid = FloatArray(n * n) { 1f }
        // Grey, with one bright spot on the rim, which the outline hides.
        assertEquals(null, Logic.pixelPicture(FloatArray(n * n) { if (it == 5) 1f else .5f }, solid, n))
        assertEquals(true, Logic.pixelPicture(FloatArray(n * n) { if (it % n < 6) .1f else .9f }, solid, n) != null)
    }

    @Test fun aNewBlockGoesAboveTheApps() {
        fun on(l: List<Pair<String, Boolean>>) = l.filter { it.second }.map { it.first }
        var l = Logic.toggleBlock(Logic.presetBlocks("list"), "steps")
        assertEquals(listOf("clock", "weather", "info", "music", "alerts", "steps", "apps"), on(l))
        l = Logic.toggleBlock(Logic.toggleBlock(l, "screen"), "month")
        assertEquals(listOf("clock", "weather", "info", "music", "alerts", "steps", "screen", "apps", "month"), on(l))
        assertEquals(Logic.BLOCKS.sorted(), l.map { it.first }.sorted())
        l = Logic.toggleBlock(l, "steps") // off again
        assertEquals(false, "steps" in on(l))
    }

    @Test fun movingAnAppKeepsTheHiddenOnes() {
        val all = listOf("a", "gone", "b", "c", "extra")
        assertEquals(listOf("c", "gone", "a", "b", "extra"), Logic.reorder(all, listOf("a", "b", "c"), 2, 0))
        assertEquals(all, Logic.reorder(all, listOf("a", "b", "c"), 1, 1))
    }

    @Test fun theLightEditionLeavesOutWhatNeedsAccess() {
        val all = Logic.presetBlocks("dashboard")
        assertEquals(all, Logic.forEdition(all, true))
        val light = Logic.forEdition(all, false).map { it.first }
        assertEquals(Logic.BLOCKS - setOf("alerts"), Logic.BLOCKS.filter { it in light })
    }

    @Test fun musicIsToldFromOtherSounds() {
        assertTrue(Logic.isMusic(1, 2)) // a music player
        assertTrue(Logic.isMusic(1, 0)) // a player that says little
        assertFalse(Logic.isMusic(1, 3)) // a film
        assertFalse(Logic.isMusic(2, 1)) // a call
        assertFalse(Logic.isMusic(4, 4)) // an alarm
        assertFalse(Logic.isMusic(14, 2)) // a game
    }

    @Test fun songNamesFromPlayers() {
        val spotify = "com.spotify.music"
        val a = Logic.song(null, " Night\n Drive", "The Pixels", spotify, true, 200, 0, 1000)!!
        assertEquals("Night" to "The Pixels", a.title to a.artist)
        assertEquals(200_000L, a.length) // seconds
        assertEquals(200_000L, Logic.song(null, "A", null, null, null, 200_000, null, 0)!!.length) // milliseconds
        assertTrue(a.fits(true, 201_000) && a.fits(false, 5000))
        assertFalse("an old name does not stay", a.fits(true, 300_000))
        // a pause without a name in it
        val p = Logic.song(a, null, null, spotify, false, null, 50_000, 60_000)!!
        assertEquals("Night" to "The Pixels", p.title to p.artist)
        assertTrue(p.fits(false, 900_000))
        assertFalse("another player is heard", p.fits(true, 61_000))
        // going on after the pause: the rest of the song counts from now
        val on = Logic.song(p, null, null, spotify, true, null, 50_000, 900_000)!!
        assertTrue(on.fits(true, 1_050_000) && !on.fits(true, 1_100_000))
        assertEquals("the next song has no old artist", null, Logic.song(on, "B", null, spotify, null, null, null, 0)!!.artist)
        assertEquals(on, Logic.song(on, " ", null, null, true, 5, 5, 0)) // nothing known about another player
        assertEquals(null, Logic.song(null, null, null, null, true, null, null, 0))
        assertTrue(Logic.song(null, "x".repeat(500_000), "\u0000", null, true, Long.MAX_VALUE, Long.MIN_VALUE, 0)!!.title.length <= 80)
    }

    @Test fun hugeOrBrokenTextIsHarmless() {
        val junk = listOf("", "\u0000", "\n\n\n", ",,,::", "a".repeat(1_000_000), " \t".repeat(200_000), "\uD83D", "1".repeat(50_000) + "\n" + "0x\n".repeat(50_000))
        for (j in junk) {
            assertEquals(Logic.BLOCKS.sorted(), Logic.parseBlocks(j, "list").map { it.first }.sorted())
            val tasks = Logic.parseTasks(j)
            assertTrue(tasks.size <= 500)
            Logic.parseStyles(j)
            assertTrue((Logic.oneLine(j, 60) ?: "").length <= 60)
            assertTrue(Logic.addTask(emptyList(), j).all { it.text.length <= 500 && '\n' !in it.text })
        }
    }

    @Test fun shortcutKeysAreSafeToSave() {
        val key = Logic.shortcutKey("com.x", "a b\nc=1#/2")
        assertEquals("com.x/@a+b%0Ac%3D1%23%2F2", key)
        assertEquals(mapOf(key to "shape"), Logic.parseStyles(Logic.formatStyles(mapOf(key to "shape"))))
    }

    @Test fun focusPausesOnlyPickedAppsWhileOn() {
        val picked = listOf("a", "b")
        assertEquals(true, Logic.paused(true, picked, "a", null, 100))
        assertEquals(false, Logic.paused(false, picked, "a", null, 100))
        assertEquals(false, Logic.paused(true, picked, "c", null, 100))
        assertEquals(false, Logic.paused(true, picked, "a", 101, 100))
        assertEquals(true, Logic.paused(true, picked, "a", 100, 100))
    }

    @Test fun anAppPausedByHandComesBeforeFocus() {
        val held = listOf("a/x", "b/y")
        assertEquals("app", Logic.heldBy(held, "a/x", true))
        assertEquals("app", Logic.heldBy(held, "b/y", false))
        assertEquals("focus", Logic.heldBy(held - "a/x", "a/x", true))
        assertEquals(null, Logic.heldBy(held - "a/x", "a/x", false))
        assertEquals(setOf("a", "b"), Logic.quietApps(held + "c/@page" + "d/z#10"))
        assertEquals(emptySet<String>(), Logic.quietApps(emptyList()))
    }

    @Test fun distanceComesFromSteps() {
        assertEquals(0, Logic.distance(0, false))
        assertEquals(6, Logic.distance(950, false)) // 665 m
        assertEquals(112, Logic.distance(16092, false))
        assertEquals(69, Logic.distance(16092, true))
        assertEquals(864, Logic.distance(123456, false))
        assertEquals(listOf(true, true, false, false), listOf("US", "gb", "BD", "").map { Logic.usesMiles(it) })
    }

    @Test fun phonesWallpaperFollowsTheDefaultLauncher() {
        fun step(default: Boolean, on: Boolean, applied: Boolean, ours: Boolean, same: Boolean = true) = Logic.wallStep(default, on, applied, ours, same)
        assertEquals(Logic.WallStep.APPLY, step(true, true, false, false))
        assertEquals(Logic.WallStep.NOTHING, step(false, true, false, false)) // only installed
        assertEquals(Logic.WallStep.NOTHING, step(true, false, false, false))
        assertEquals(Logic.WallStep.NOTHING, step(true, true, true, true))
        assertEquals(Logic.WallStep.APPLY, step(true, true, true, true, same = false)) // a new colour
        assertEquals(Logic.WallStep.GIVE_BACK, step(false, true, true, true))
        assertEquals(Logic.WallStep.GIVE_BACK, step(false, true, true, true, same = false))
        assertEquals(Logic.WallStep.GIVE_BACK, step(true, false, true, true))
        assertEquals(Logic.WallStep.SWITCH_OFF, step(true, true, true, false)) // picked in Android's settings
        assertEquals(Logic.WallStep.FORGET, step(false, true, true, false)) // the switch stays on for next time
        assertEquals(Logic.WallStep.FORGET, step(true, false, true, false))
    }

    @Test fun ourLockPictureLeavesWithUs() {
        assertEquals(Logic.LockStep.WATCH, Logic.lockStep(true, true, false))
        assertEquals(Logic.LockStep.WATCH, Logic.lockStep(true, true, true))
        assertEquals(Logic.LockStep.TAKE_OFF, Logic.lockStep(false, true, true))
        assertEquals(Logic.LockStep.STAY, Logic.lockStep(false, true, false)) // never was the default launcher
        for (d in listOf(true, false)) for (w in listOf(true, false)) assertEquals(Logic.LockStep.STAY, Logic.lockStep(d, false, w)) // someone's own
    }

    @Test fun aPhotoIsCutToTheScreen() {
        assertEquals(listOf(1550, 0, 900, 2000), Logic.middle(4000, 2000, 1080, 2400).toList())
        assertEquals(listOf(0, 800, 1080, 2400), Logic.middle(1080, 4000, 1080, 2400).toList())
        assertEquals(listOf(0, 0, 1080, 2400), Logic.middle(1080, 2400, 1080, 2400).toList())
    }

    @Test fun codesAreReadableAndForgiving() {
        val random = kotlin.random.Random(1)
        val codes = List(200) { Logic.newCode(random) }
        assertEquals(200, codes.toSet().size)
        assertEquals(true, codes.all { it.length == Logic.CODE_LENGTH && it.none { c -> c in "O0I1S5Z2B8" } })
        assertEquals("K7PX4MQ9", Logic.cleanCode(" k7px 4mQ9 "))
    }

    @Test fun sunRunsForwardsAndBack() {
        assertEquals(6, Icons.reel("sun").size)
        assertEquals(6, Icons.reel("rain").size)
    }

    @Test fun blocksAreNotCutInHalf() {
        val tops = listOf(0, 100, 300)
        val ends = listOf(100, 300, 700)
        assertEquals(-1 to 0, Logic.fold(700, tops, ends, 90))
        assertEquals(2 to 20, Logic.fold(320, tops, ends, 90)) // a small piece goes below the fold
        assertEquals(2 to 0, Logic.fold(500, tops, ends, 90)) // a big piece stays
        assertEquals(2 to 0, Logic.fold(300, tops, ends, 90)) // fits exactly
        assertEquals(0 to 0, Logic.fold(50, tops, ends, 90)) // never pushes the first block away
        assertEquals(-1 to 0, Logic.fold(300, listOf(0, 300), listOf(300, 300), 90)) // an empty block does not count
    }

    @Test fun notificationsThatOnlyFlashAreNotShown() {
        val s = Logic.Settle(700, 3000)
        assertEquals(setOf("old") to -1L, s.check(setOf("old"), 10_000)) // there from the start
        assertEquals(setOf("old") to 700L, s.check(setOf("old", "blip"), 20_000))
        assertEquals(setOf("old") to -1L, s.check(setOf("old"), 20_016))
        assertEquals(setOf("old") to 700L, s.check(setOf("old", "blip"), 21_000)) // flashing twice does not help
        assertEquals(setOf("old") to 200L, s.check(setOf("old", "blip"), 21_500))
        assertEquals(setOf("old", "blip") to -1L, s.check(setOf("old", "blip"), 21_700)) // it stays, so it shows
        assertEquals(emptySet<String>() to -1L, s.check(emptySet(), 22_000))
        assertEquals(setOf("old") to -1L, s.check(setOf("old"), 22_100)) // replaced by its app: back at once
        assertEquals(emptySet<String>() to 700L, s.check(setOf("blip"), 40_000)) // long gone counts as new
    }

    @Test fun catFollowsTheSteps() {
        val moods = listOf(0, 1999, 2000, 3999, 4000, 6000, 7999, 8000, 30000).map { Cat.mood(it, 8000) }
        assertEquals(listOf("catsleep", "catsleep", "catyawn", "catyawn", "catfly", "catplay", "catplay", "cathappy", "cathappy"), moods)
        assertEquals("catsleep", Cat.mood(-5, 8000))
        for (name in Cat.CHOICES + Cat.LOVE + Cat.STORY + Cat.DANCE) for (f in Icons.reel(name)) assertEquals(name, setOf(24), f.map { it.length }.toSet() + f.size)
    }

    @Test fun catDoesWhatWasChosen() {
        assertEquals("catplay", Cat.shows(Cat.ALL, 6500, 8000, false, 0))
        assertEquals(Cat.WALK, Cat.shows(Cat.ALL, 6500, 8000, true, 0))
        assertEquals(Cat.WALK, Cat.shows(Cat.ALL, null, 8000, true, 0))
        val story = Cat.reel(Cat.STORY)!!
        assertTrue(story.size * 220 in 50_000..70_000)
        for (name in Cat.CHOICES) assertTrue(name, Cat.reel(name)!!.count { p -> story.any { it.contentEquals(p) } } >= Cat.reel(name)!!.size * 3 / 4)
        assertTrue("the walk with the headphones", Cat.reel(Cat.TUNE)!!.all { p -> story.any { it.contentEquals(p) } })
        assertTrue("ends asleep, as it begins", Cat.reel("catsleep")!!.any { it.contentEquals(story.last()) } && Cat.reel("catsleep")!!.any { it.contentEquals(story.first()) })
        for (n in listOf(null, 0, 6500)) {
            assertEquals(Cat.STORY, Cat.shows(Cat.STORY, n, 8000, false, 0))
            assertEquals("it walks along, also in the story", Cat.WALK, Cat.shows(Cat.STORY, n, 8000, true, 0))
        }
        assertFalse(Cat.STORY in Cat.NAMES || Cat.STORY in Cat.CHOICES)
        for (c in Cat.CHOICES) for (n in listOf(null, 0, 9000)) for (w in listOf(true, false)) assertEquals(c, Cat.shows(c, n, 8000, w, 0))
        for (c in listOf(Cat.ALL, Cat.STORY)) {
            assertEquals("walks along with its headphones on", Cat.TUNE, Cat.shows(c, 6500, 8000, true, 0, music = true))
            assertEquals(Cat.DANCE, Cat.shows(c, 6500, 8000, false, 0, music = true))
        }
        for (w in listOf(true, false)) assertEquals("already has its headphones on", Cat.TUNE, Cat.shows(Cat.TUNE, 6500, 8000, w, 0, music = true))
        for (c in Cat.CHOICES - Cat.TUNE) for (w in listOf(true, false)) assertEquals(Cat.DANCE, Cat.shows(c, 6500, 8000, w, 0, music = true))
        // Without steps it does them all, ten minutes each.
        assertEquals(Cat.NAMES, (0L..4L).map { Cat.shows(Cat.ALL, null, 8000, false, it * 600_000 + 5) })
    }

    @Test fun savedHomesWithTheOldCatBlockStillLoad() {
        val old = Logic.parseBlocks("clock:1,cat:1,steps:1,apps:1", "dashboard")
        assertEquals(listOf("clock", "steps", "apps"), old.filter { it.second }.map { it.first })
        assertEquals(Logic.BLOCKS.sorted(), old.map { it.first }.sorted())
    }

    @Test fun everyEventIsSaidOnce() {
        val boxing = Logic.eventKey("Boxing Day", 26)
        val birthday = Logic.eventKey("Mushfiq's birthday", 27)
        val eve = Logic.eventKey("New Year's Eve", 31)
        val lesson = Logic.eventKey("Class", 28)
        val later = Logic.eventKey("Class", 35)
        val coming = listOf(boxing, Logic.eventKey("boxing  day ", 26), birthday, lesson, eve, later)
        fun once(event: Boolean, holiday: Boolean, list: Boolean, all: List<String> = coming) =
            Logic.showOnce(all, { it }, if (event) birthday else null, if (holiday) boxing else null, boxing, list)
        assertEquals(listOf(lesson, eve) to false, once(true, true, true))
        assertEquals(listOf(boxing, lesson) to false, once(true, false, true))
        assertEquals(listOf(birthday, lesson) to false, once(false, true, true))
        assertEquals(listOf(boxing, birthday) to false, once(false, false, true)) // the list alone, a double holiday once
        assertEquals(emptyList<String>() to true, once(true, false, false)) // only the line can name it
        assertEquals(emptyList<String>() to false, once(false, true, false))
        assertEquals(emptyList<String>() to true, once(false, false, false))
        assertEquals(emptyList<String>() to false, once(true, true, true, listOf(boxing, birthday)))
        assertEquals(listOf(lesson, later) to false, once(true, true, true, listOf(boxing, birthday, lesson, later))) // weekly
        assertEquals(listOf(birthday, lesson) to true, once(false, false, true, listOf(birthday, lesson, eve))) // too far down for the list
        assertEquals(emptyList<String>() to false, Logic.showOnce(emptyList<String>(), { it }, null, null, null, true))
    }

    @Test fun theCatSitsWhereNothingIsCovered() {
        fun shelf(name: String, y: Int, vararg taken: Logic.Box) = Logic.Shelf(name, y, 0, 400, taken.toList())
        val free = shelf("a", 200)
        assertEquals(Logic.Spot("a", 150, 100), Logic.catSpot(listOf(free), 150, 200, 100))
        assertEquals(300, Logic.catSpot(listOf(free), 900, 200, 100)!!.x) // stays on the line
        // On a text: right beside it, on the closer side.
        val text = Logic.Box(120, 150, 260, 190)
        assertEquals(260, Logic.catSpot(listOf(shelf("a", 200, text)), 200, 200, 100)!!.x)
        assertEquals(20, Logic.catSpot(listOf(shelf("a", 200, text)), 60, 200, 100)!!.x)
        // Only the empty top of the picture may touch something; what is below the line does not matter.
        assertEquals(200, Logic.catSpot(listOf(shelf("a", 200, Logic.Box(0, 50, 400, 112), Logic.Box(0, 200, 400, 300))), 200, 200, 100)!!.x)
        // A crowded line: the next one.
        val full = shelf("a", 200, Logic.Box(80, 150, 330, 190))
        assertEquals("b", Logic.catSpot(listOf(full, shelf("b", 500)), 100, 200, 100)!!.name)
        assertEquals(null, Logic.catSpot(listOf(full), 100, 200, 100))
        assertEquals("a", Logic.catSpot(listOf(full), 100, 200, 70)!!.name) // a smaller cat fits
        assertEquals(null, Logic.catSpot(listOf(Logic.Shelf("short", 200, 0, 50, emptyList())), 0, 200, 100))
        assertEquals(null, Logic.catSpot(emptyList(), 0, 0, 100))
    }

    @Test fun theCatStaysWhereItIsPut() {
        val home = Logic.Box(0, 0, 1000, 1000)
        fun spot(x: Int, y: Int, vararg taken: Logic.Box) = Logic.freeSpot(home, taken.toList(), x, y, 100)
        assertEquals(437 to 211, spot(437, 211))
        assertEquals(900 to 0, spot(990, -40)) // never outside
        // On a text it goes to the closest side.
        val text = Logic.Box(400, 400, 700, 460)
        assertEquals(700 to 390, spot(660, 390, text))
        assertEquals(300 to 390, spot(320, 390, text))
        assertEquals(500 to 300, spot(500, 320, text))
        assertEquals(500 to 448, spot(500, 430, text)) // its empty top may touch what is above
        assertEquals(500 to 450, spot(500, 450, text))
        // Between two texts with too little room: past them.
        assertEquals(700 to 390, spot(650, 390, text, Logic.Box(0, 300, 380, 600)))
        assertEquals(null, spot(500, 500, home))
        assertEquals(null, Logic.freeSpot(Logic.Box(0, 0, 90, 500), emptyList(), 0, 0, 100))
        // Checked against looking everywhere.
        val rnd = java.util.Random(7)
        repeat(60) {
            val boxes = List(12) { Logic.Box(rnd.nextInt(50), rnd.nextInt(50), 0, 0).let { b -> Logic.Box(b.left, b.top, b.left + 1 + rnd.nextInt(16), b.top + 1 + rnd.nextInt(8)) } }
            val x = rnd.nextInt(44)
            val y = rnd.nextInt(44)
            val found = Logic.freeSpot(Logic.Box(0, 0, 60, 60), boxes, x, y, 16)
            var least = Int.MAX_VALUE
            for (i in 0..44) for (j in 0..44) if (boxes.none { it.left < i + 16 && it.right > i && it.top < j + 16 && it.bottom > j + 2 }) least = minOf(least, (i - x) * (i - x) + (j - y) * (j - y))
            assertEquals(least, found?.let { (it.first - x) * (it.first - x) + (it.second - y) * (it.second - y) } ?: Int.MAX_VALUE)
        }
    }

    @Test fun theCatsPlaceIsSaved() {
        val p = Logic.CatPlace("holiday", .75f, 88.5f, 420f, true)
        assertEquals(p, Logic.catPlace(p.toString()))
        for (old in listOf(null, "steps", "event#0|0.95", "search|1.0", "a|b|c|d|e", "a|NaN|1|1|1")) assertEquals(null, Logic.catPlace(old))
    }

    @Test fun smallBlocksTradePlaces() {
        val list = Logic.parseBlocks("clock:1,weather:1,music:1,screen:1,steps:0,event:1,holiday:1,apps:1", "dashboard")
        val now = Logic.swapBlocks(list, "screen", "holiday")
        assertEquals("clock:1,weather:1,music:1,holiday:1,steps:0,event:1,screen:1,apps:1", Logic.formatBlocks(now.take(8)))
        assertEquals(list, Logic.swapBlocks(now, "screen", "holiday"))
        assertEquals(list, Logic.swapBlocks(list, "screen", "gone"))
        // The cat stays where it is, whichever block is there now.
        assertEquals("screen|0.5|66.8|403.0|1", Logic.swapPlace("holiday|0.5|66.8|403.0|1", "screen", "holiday"))
        assertEquals("holiday#1|0.5", Logic.swapPlace("screen#1|0.5", "screen", "holiday"))
        for (same in listOf(null, "steps", "event#0|1.0", "search|1.0")) assertEquals(same, Logic.swapPlace(same, "screen", "steps"))
    }

    @Test fun bigBlocksMoveUpAndDown() {
        val list = Logic.parseBlocks("clock:1,weather:1,focus:0,music:1,screen:1,steps:1,apps:1,tasks:1", "dashboard").take(8)
        fun moved(block: String, before: String?, after: String? = null) = Logic.moveBlock(list, block, before, after).joinToString(" ") { it.first }
        assertEquals("weather focus clock music screen steps apps tasks", moved("clock", "music"))
        assertEquals("music clock weather focus screen steps apps tasks", moved("music", "clock"))
        assertEquals("clock focus music screen steps apps tasks weather", moved("weather", null, "tasks"))
        assertEquals("clock weather focus music tasks screen steps apps", moved("tasks", "screen")) // above both small ones
        assertEquals(list, Logic.moveBlock(list, "weather", "focus", null))
        assertEquals(list, Logic.moveBlock(list, "gone", "music", null))
        assertEquals(list, Logic.moveBlock(list, "music", null, "gone"))
        assertEquals(listOf("focus" to false), Logic.moveBlock(list, "clock", "music", null).filter { !it.second })
    }

    @Test fun animationsAreSwitchedOneByOne() {
        assertEquals(emptySet<Moves>(), Moves.off(null, true))
        assertEquals(setOf(Moves.WEATHER, Moves.CUP, Moves.CAT), Moves.off(null, false)) // the old single switch was off
        assertEquals(setOf(Moves.CAT), Moves.off("cat", false))
        assertEquals(emptySet<Moves>(), Moves.off("", false))
        assertEquals(setOf(Moves.MUSIC), Moves.off("gone,music,,", true))
        assertEquals(Moves.entries.size, Moves.entries.map { it.key }.toSet().size)
        for (m in Moves.entries) assertEquals(m.key, true, Icons.reel(m.sample).size > 1)
    }

    @Test fun phonesOwnWeatherAppComesFirst() {
        assertEquals(listOf("com.miui.weather2", "org.some.weather"), Logic.weatherApps(listOf("org.some.weather", "com.chat", "com.miui.weather2")))
        assertEquals(emptyList<String>(), Logic.weatherApps(listOf("com.chat")))
    }

    @Test fun picturesTakeTurns() {
        assertEquals(10, Logic.untilTurn(0, 10, 44))
        assertEquals(1, Logic.untilTurn(9, 10, 44))
        assertEquals(44, Logic.untilTurn(10, 10, 44)) // its turn is now, so the next one is a round later
        assertEquals(43, Logic.untilTurn(55, 10, 44))
        assertEquals(22, Logic.untilTurn(0, 0, 22))
        for (m in Moves.entries) assertEquals(m.key, true, m.first < m.every)
    }

    @Test
    fun areaNameIsTheCityUnlessThePositionIsExact() {
        val wider = listOf("Dhaka", "Dhaka District", "Dhaka Division")
        assertEquals("Mirpur", Logic.areaName("Mirpur", wider, true))
        assertEquals("Dhaka", Logic.areaName("Mirpur", wider, false))
        assertEquals("Dhaka", Logic.areaName("Ward-49", wider, true))
        assertEquals("Chattogram", Logic.areaName("10 No. North Kattali Ward", listOf("Chattogram", null, null), true))
        assertEquals("Feni", Logic.areaName(null, listOf("Feni", "Feni District", null), true))
        assertEquals("Mirpur", Logic.areaName("Mirpur", listOf(null, null, null), false))
        assertEquals(null, Logic.areaName(null, listOf(null, null, null), true))
    }

    @Test
    fun lilyFillsItsRows() {
        val wide = IntArray(Lily.ROWS)
        Lily.read { x, y, n, shade ->
            assertEquals(wide[y], x)
            wide[y] += n
            assertTrue(shade in Lily.DARK.indices)
        }
        assertTrue(wide.all { it == Scene.COLS })
        val drawn = IntArray(Rickshaw.ROWS)
        Lily.read(Rickshaw.CELLS) { x, y, n, shade ->
            assertEquals(drawn[y], x)
            drawn[y] += n
            assertTrue(shade in Rickshaw.FULL.indices)
        }
        assertTrue(drawn.all { it == Scene.COLS })
        assertEquals(Rickshaw.FULL.size, Rickshaw.HOME.size)
        for (s in listOf(Lily.DARK, Lily.LIGHT, Lily.DARK_HOME, Lily.LIGHT_HOME)) assertEquals(7, s.size)
    }

    @Test
    fun screenTimeStartsAtMidnight() {
        val c = Logic.ScreenCount(longArrayOf(1000, 2000, 3000), setOf("a", "b"), 2)
        c.add(900, 1, "a", "x") // open since before the first day
        c.add(1100, 2, "a", "x")
        c.add(1100, 1, "home", "h") // home does not count
        c.add(1500, 2, "home", "h")
        c.add(1900, 1, "a", "x") // across midnight, for a while beside another app
        c.add(2050, 1, "b", "y")
        c.add(2100, 2, "a", "x")
        c.add(2100, 7, "b", "y") // not one of ours
        c.add(2200, 16, "android", null) // the screen goes off, and nothing else is said
        c.add(2500, 1, "b", "y")
        c.end(2600) // still open now
        assertEquals(listOf(200L, 300L), c.ms.toList())
        val v = Logic.ScreenCount(longArrayOf(0, 1000), setOf("a"), 23)
        v.add(100, 1, "a", "x")
        v.add(300, 2, "a", "x") // still to be seen while home slides in
        v.add(310, 1, "home", "h")
        v.add(400, 23, "a", "x")
        v.end(900)
        assertEquals(300L, v.ms[0])
        // From one page of the settings to the next and on: they have the same name, and the old one leaves last.
        val s = Logic.ScreenCount(longArrayOf(0, 10_000), setOf("s"), 23)
        for ((t, e) in listOf(100 to 1, 200 to 2, 200 to 1, 250 to 2, 250 to 1, 300 to 23, 310 to 23, 900 to 2, 950 to 23)) s.add(t.toLong(), e, "s", "sub")
        s.add(2000, 1, "s", "sub")
        s.add(2100, 23, "s", "sub") // it crashed
        s.end(9000)
        assertEquals(950L, s.ms[0])
        // The same page was covered for a moment and came back; much later it leaves, and Android left the pause out.
        val r = Logic.ScreenCount(longArrayOf(0, 1_000_000), setOf("c"), 23)
        for ((t, e) in listOf(1000 to 1, 60_000 to 2, 67_000 to 1, 117_000 to 23)) r.add(t.toLong(), e, "c", "tab")
        r.end(500_000)
        assertEquals(116_000L, r.ms[0])
        val days = mapOf(5L to 10, 6L to 0)
        assertEquals(days, Logic.parseDays(Logic.formatDays(days)))
        for (bad in listOf(null, "", "x", "5", "5:y")) assertEquals(bad, emptyMap<Long, Int>(), Logic.parseDays(bad))
    }
}
