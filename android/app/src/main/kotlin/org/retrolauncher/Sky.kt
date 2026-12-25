package org.retrolauncher

/**
 * The moving weather pictures, drawn by code on a 24 x 24 grid. Each is a short loop whose last frame
 * leads back into the first. The first frame is also the still picture when the animation is off.
 */
object Sky {
    private const val N = 24
    private val made = HashMap<String, List<Array<String>>>()

    val names = listOf(
        "moon", "partly", "partlynight", "cloud", "fog", "drizzle", "rain", "heavy", "showers", "showersnight",
        "sleet", "snow", "storm", "hail",
    )

    fun reel(name: String): List<Array<String>>? {
        if (name !in names) return null
        return made.getOrPut(name) { List(if (name == "cloud") 2 * CLOSE else if (name == "partly" || name == "partlynight") APART else if (name == "fog") 16 else if (name == "storm" || name == "hail") 12 else if (name in FALLING) 6 else 8) { frame(name, it) } }
    }

    private val FALLING = setOf("drizzle", "rain", "heavy", "showers", "showersnight", "sleet", "snow")

    private class Grid {
        val at = Array(N) { CharArray(N) { '.' } }
        fun dot(x: Int, y: Int, c: Char = '#') {
            if (x in 0 until N && y in 0 until N) at[y][x] = c
        }
        fun disc(cx: Double, cy: Double, r: Double, c: Char = '#') {
            for (y in 0 until N) for (x in 0 until N) if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) at[y][x] = c
        }
        fun art(x: Int, y: Int, vararg rows: String) = rows.forEachIndexed { j, r -> r.forEachIndexed { i, c -> if (c == '#') dot(x + i, y + j) } }
        fun rows() = Array(N) { String(at[it]) }
    }

    private val CLOUD = arrayOf(
        "........#####.......",
        "......#########.....",
        ".....###########....",
        "..##############....",
        ".#################..",
        "####################",
        "####################",
        "####################",
        ".##################.",
        "..################..",
    )

    /** A cloud with a clear edge around it, so it stands out from whatever is behind. */
    private fun Grid.cloud(x: Int, y: Int, ink: Char = '#') {
        for (pass in 0..1) CLOUD.forEachIndexed { j, r ->
            r.forEachIndexed { i, c ->
                if (c == '#') {
                    if (pass == 1) dot(x + i, y + j, ink)
                    else for (b in -1..1) for (a in -1..1) dot(x + i + a, y + j + b, '.')
                }
            }
        }
    }

    /**
     * Clouds that cross the whole picture: as one leaves on one side, the next comes in on the other, [every] dots behind it.
     * They fade in the two outer columns, so they are not chopped off at the edge.
     */
    private fun Grid.drift(x: Int, y: Int, every: Int, ink: Char = '#') {
        val sky = Grid()
        val first = Math.floorMod(x, every)
        for (at in listOf(first - every, first)) sky.cloud(at, y, ink)
        for (at in listOf(first - every, first)) CLOUD.forEachIndexed { j, r ->
            for (b in -1..1) for (i in r.indices) if (r[i] == '#') for (a in -1..1) dot(at + i + a, y + j + b, '.')
        }
        for (j in 0 until N) for (i in 0 until N) {
            val c = sky.at[j][i]
            val edge = minOf(i, N - 1 - i)
            val odd = (i + j) % 2 == 1
            if (c != '.') at[j][i] = when {
                edge >= 2 -> c
                ink == '+' -> if (odd) '+' else '.'
                edge == 1 -> if (odd) '#' else '+'
                else -> if (odd) '+' else '.'
            }
        }
    }

    /** Small sun whose rays take turns, or a moon with a blinking star, for behind a cloud. */
    private fun Grid.light(day: Boolean, f: Int) {
        if (day) {
            disc(16.5, 7.5, 4.3)
            val far = f % 4 < 2
            for (d in if (far) 6..7 else 6..6) for (i in 0..1) {
                dot(16 + i, 7 - d); dot(16 + i, 8 + d); dot(17 + d, 7 + i); dot(16 - d, 7 + i)
            }
            for (d in if (far) 4..4 else 4..5) {
                dot(17 + d, 7 - d); dot(16 - d, 7 - d); dot(17 + d, 8 + d)
            }
        } else {
            disc(17.5, 6.0, 5.6)
            disc(20.5, 4.0, 4.8, '.')
            star(21, 3, f % 4 < 2)
        }
    }

    private fun Grid.star(x: Int, y: Int, big: Boolean) {
        dot(x, y)
        if (big) {
            dot(x - 1, y); dot(x + 1, y); dot(x, y - 1); dot(x, y + 1)
        }
    }

    /** Things falling out of the cloud, two lines lower each frame. [starts] are x and first height. */
    private fun Grid.fall(f: Int, top: Int, starts: List<Pair<Int, Int>>, draw: Grid.(Int, Int, Int) -> Unit) {
        val sky = Grid()
        starts.forEachIndexed { i, (x, y) -> sky.draw(x, top + (y + f * 2) % 12, i) }
        for (y in top until N) for (x in 0 until N) if (sky.at[y][x] != '.') at[y][x] = sky.at[y][x]
    }

    private fun Grid.drop(x: Int, y: Int, long: Int) {
        for (i in 0 until long) dot(x - i / 2, y + i)
    }

    private fun Grid.flake(x: Int, y: Int) = star(x, y, true)

    private fun Grid.bolt(on: Boolean) {
        if (on) art(8, 11, "....####", "...####.", "..####..", ".####...", ".#######", "...####.", "...###..", "..###...", "..##....", ".##.....", ".#......")
    }

    private fun frame(name: String, f: Int): Array<String> {
        val g = Grid()
        when (name) {
            "moon" -> {
                g.disc(10.5, 12.5, 8.6)
                g.disc(14.5, 9.5, 7.6, '.')
                g.star(18, 5, f % 8 < 4)
                g.star(14, 10, f % 8 in 2..5)
                g.star(20, 13, f % 8 >= 4)
            }
            "partly", "partlynight" -> {
                g.light(name == "partly", f)
                g.drift(1 + f, 11, APART)
            }
            "cloud" -> {
                // The far clouds go the other way, half as fast as the near ones.
                g.drift(4 - f / 2, 3, CLOSE, '+')
                g.drift(f, 10, CLOSE)
            }
            "fog" -> {
                // A dim sun or moon sinking into lines of mist. The lines drift slowly, each its own way, with faded ends.
                g.disc(11.5, 7.0, 6.2, '+')
                for ((y, from, to) in MIST) {
                    val drift = SWAY[(f / 2 + y / 4 * 3) % 8] - 2
                    for (x in from + drift - 1..to + drift + 1) for (t in -1..2) g.dot(x, y + t, '.')
                    for (x in from + drift..to + drift) for (t in 0..1) g.dot(x, y + t, if (x < from + drift + 2 || x > to + drift - 2) '+' else '#')
                }
            }
            "drizzle" -> {
                g.cloud(2, 1)
                g.fall(f, 12, listOf(5 to 0, 10 to 6, 15 to 2, 20 to 8)) { x, y, _ -> drop(x, y, 2) }
            }
            "rain" -> {
                g.cloud(2, 1)
                g.fall(f, 12, listOf(5 to 1, 9 to 7, 13 to 3, 17 to 9, 21 to 5, 7 to 10)) { x, y, _ -> drop(x, y, 4) }
            }
            "heavy" -> {
                g.cloud(2, 1)
                g.fall(f, 12, listOf(4 to 1, 7 to 7, 10 to 3, 13 to 9, 16 to 1, 19 to 6, 22 to 2, 5 to 9, 11 to 11, 17 to 8)) { x, y, _ ->
                    drop(x, y, 5)
                    drop(x + 1, y, 5)
                }
            }
            "showers", "showersnight" -> {
                g.light(name == "showers", f)
                g.cloud(0, 6)
                g.fall(f, 17, listOf(4 to 0, 9 to 6, 14 to 2, 19 to 8, 7 to 9, 16 to 5)) { x, y, _ -> drop(x, y, 3) }
            }
            "sleet" -> {
                g.cloud(2, 1)
                g.fall(f, 12, listOf(5 to 2, 9 to 8, 13 to 4, 17 to 10, 21 to 1)) { x, y, i -> if (i % 2 == 0) drop(x, y, 4) else flake(x, y) }
            }
            "snow" -> {
                g.cloud(2, 1)
                val sway = if (f % 6 < 3) 0 else 1
                g.fall(f, 12, listOf(4 to 2, 9 to 8, 14 to 4, 19 to 10)) { x, y, i -> flake(x + if (i % 2 == 0) sway else -sway, y) }
            }
            "storm", "hail" -> {
                g.cloud(2, 1)
                val lit = f == 0 || f == 1 || f == 3
                if (name == "storm") g.fall(f, 12, listOf(4 to 2, 7 to 8, 18 to 4, 21 to 10)) { x, y, _ -> drop(x, y, 4) }
                else g.fall(f, 12, listOf(3 to 2, 6 to 8, 17 to 4, 20 to 10)) { x, y, _ -> art(x, y, "##", "##") }
                g.bolt(lit)
            }
        }
        return g.rows()
    }

    /** Each line of mist: its height, and where it starts and ends. */
    private val MIST = listOf(Triple(8, 5, 18), Triple(12, 2, 12), Triple(12, 15, 21), Triple(16, 3, 8), Triple(16, 11, 21), Triple(20, 5, 17))
    /** From one cloud to the next: close together on a cloudy day, with a clear moment between them when it is partly cloudy. */
    private const val CLOSE = 26
    private const val APART = 36
    private val SWAY = intArrayOf(0, 1, 2, 3, 4, 3, 2, 1)
}
