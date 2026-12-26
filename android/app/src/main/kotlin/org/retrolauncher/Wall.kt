package org.retrolauncher

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.Toast
import java.io.File
import java.util.Random
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * The pixel wallpapers. Each is drawn by code on a small grid, [COLS] cells wide, where a cell holds how
 * much ink it has (0 is empty ground, 1 full ink). So they fit any screen and take the launcher's colour.
 * The top is left almost empty: that is where clocks are.
 */
class Scene private constructor(private val w: Int, private val h: Int) {
    private val cells = FloatArray(w * h)

    private fun box(x: Int, y: Int, bw: Int, bh: Int, s: Float) {
        for (j in max(0, y) until minOf(h, y + bh)) for (i in max(0, x) until minOf(w, x + bw)) cells[j * w + i] = s
    }

    private fun dot(x: Int, y: Int, s: Float) = box(x, y, 1, 1, s)

    private fun disc(cx: Int, cy: Int, r: Int, s: Float) {
        for (y in -r..r) for (x in -r..r) if (x * x + y * y <= r * r + r / 2) dot(cx + x, cy + y, s)
    }

    private fun at(k: Float) = (h * k).toInt()

    /** Fills everything below a line, column by column. */
    private fun land(s: Float, top: (Int) -> Float) {
        for (x in 0 until w) top(x).toInt().let { box(x, it, 1, h - it, s) }
    }

    private fun wave(x: Int, width: Float, shift: Float) = sin(x / width + shift) + .4f * sin(x * 2.3f / width + shift)

    private fun stars(n: Int, from: Float, to: Float, seed: Long, s: Float) {
        val r = Random(seed)
        for (i in 0 until n) {
            val x = r.nextInt(w)
            val y = at(from) + r.nextInt(at(to - from).coerceAtLeast(1))
            dot(x, y, s)
            if (i % 6 == 0) for ((a, b) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) dot(x + a, y + b, s * .6f)
        }
    }

    private fun hills() {
        disc(76, at(.66f), 11, .2f)
        land(.12f) { h * .70f + 7 * wave(it, 18f, 0f) }
        land(.26f) { h * .78f + 8 * wave(it, 24f, 2.1f) }
        land(.46f) { h * .87f + 7 * wave(it, 29f, 4.4f) }
    }

    private fun peak(cx: Int, top: Int, slope: Float, s: Float, snow: Int) {
        for (y in top until h) {
            val half = ((y - top) * slope).toInt()
            for (x in cx - half..cx + half) {
                val cap = y - top < snow + (abs(x * 7 + 3) % 5) - 2
                dot(x, y, if (cap) 0f else if (x > cx + half / 6) s else s * .7f)
            }
        }
    }

    private fun mountains() {
        disc(28, at(.60f), 8, .16f)
        peak(84, at(.62f), .75f, .18f, 9)
        peak(18, at(.67f), .85f, .22f, 8)
        peak(56, at(.70f), .8f, .32f, 10)
        land(.5f) { h * .91f + 3 * wave(it, 16f, 1f) }
    }

    private fun city() {
        disc(80, at(.60f), 9, .14f)
        fun row(seed: Long, low: Float, spread: Float, s: Float, lit: Float) {
            val r = Random(seed)
            var x = -2
            while (x < w) {
                val bw = 8 + r.nextInt(9)
                val top = at(low - r.nextFloat() * spread)
                box(x, top, bw, h - top, s)
                if (r.nextInt(3) == 0) box(x + bw / 2, top - 5, 1, 5, s)
                for (wy in top + 3 until h step 4) for (wx in x + 2 until x + bw - 2 step 3) if (r.nextInt(5) < 2) box(wx, wy, 1, 2, lit)
                x += bw + if (r.nextInt(4) == 0) 2 else 0
            }
        }
        row(5, .78f, .12f, .16f, .05f)
        row(11, .88f, .13f, .42f, .04f)
    }

    private fun sea() {
        val line = at(.72f)
        disc(54, line - 2, 15, .22f)
        for (y in line - 14 until line step 4) box(38, y, 34, 1, 0f)
        box(0, line, w, h - line, .13f)
        val r = Random(3)
        for (y in line + 1 until h step 3) {
            val half = 5 + (y - line) / 4
            repeat(3) { box(54 - half + r.nextInt(half * 2), y, 3 + r.nextInt(5), 1, 0f) }
            repeat(3) { box(r.nextInt(w), y + 1, 4 + r.nextInt(8), 1, .26f) }
        }
        // A small sailing boat.
        val y = at(.82f)
        for (i in 0 until 15) box(27 - i * 9 / 15, y - 17 + i, i * 9 / 15 + 1, 1, .4f)
        for (i in 0 until 12) box(29, y - 14 + i, i * 7 / 12 + 1, 1, .28f)
        box(28, y - 18, 1, 19, .55f)
        for (i in 0 until 4) box(16 + i, y + i, 26 - i * 2, 1, .55f)
    }

    private fun pine(cx: Int, base: Int, size: Int, s: Float) {
        for (y in 0 until size) {
            val step = size / 4
            val half = (y % step + y / 2) * 3 / 7
            box(cx - half, base - size + y, half * 2 + 1, 1, s)
        }
        box(cx - 1, base, 2, h - base, s)
    }

    private fun forest() {
        disc(34, at(.58f), 9, .14f)
        val r = Random(8)
        for ((base, size, s) in listOf(Triple(.78f, 24, .14f), Triple(.86f, 32, .28f), Triple(.95f, 40, .48f))) {
            var x = r.nextInt(8)
            while (x < w + 8) {
                pine(x, at(base) + r.nextInt(5), size + r.nextInt(10), s)
                x += size / 3 + r.nextInt(size / 3)
            }
            land(s) { h * base + 3 + 2 * wave(it, 15f, size.toFloat()) }
        }
    }

    private fun night() {
        stars(60, .08f, .80f, 21, .34f)
        val cy = at(.62f)
        for (y in -13..13) for (x in -13..13) if (x * x + y * y <= 175 && (x - 6) * (x - 6) + (y + 4) * (y + 4) > 130) dot(72 + x, cy + y, .4f)
        land(.24f) { h * .86f + 5 * wave(it, 26f, 3f) }
        land(.44f) { h * .92f + 4 * wave(it, 20f, 5f) }
    }

    private fun cloud(x: Int, y: Int, k: Int, s: Float) {
        disc(x, y, 5 * k / 4, s)
        disc(x + 8 * k / 4, y - 4 * k / 4, 8 * k / 4, s)
        disc(x + 18 * k / 4, y - k / 4, 6 * k / 4, s)
        box(x - 4 * k / 4, y, 27 * k / 4, 6 * k / 4, s)
    }

    private fun rain() {
        val r = Random(14)
        for (i in 0 until 110) {
            val x = r.nextInt(w)
            val y = at(.62f) + r.nextInt(at(.31f))
            for (j in 0 until 4) dot(x - j / 2, y + j, .3f)
        }
        cloud(62, at(.56f), 5, .16f)
        cloud(16, at(.61f), 6, .3f)
        box(0, at(.94f), w, h, .4f)
        for (i in 0 until 14) box(r.nextInt(w), at(.94f) + 1 + r.nextInt(at(.05f)), 4 + r.nextInt(8), 1, .2f)
    }

    private fun planet() {
        stars(55, .08f, .97f, 33, .3f)
        val cx = 60
        val cy = at(.74f)
        val r = 24
        fun ring(front: Boolean) {
            for (y in -14..14) for (x in -42..42) {
                val d = sqrt((x * x) / 1764f + ((y + x / 5f) * (y + x / 5f)) / 81f)
                if (d in .8f..1f && (y + x / 5f > 0) == front) dot(cx + x, cy + y, .46f)
            }
        }
        ring(false)
        disc(cx, cy, r, .16f)
        for (y in -r..r) for (x in -r..r) if (x * x + y * y <= r * r + r / 2) {
            if ((x + 9) * (x + 9) + (y + 9) * (y + 9) > 26 * 26) dot(cx + x, cy + y, .34f)
            else if ((y + 40) % 9 < 2) dot(cx + x, cy + y, .24f)
        }
        ring(true)
        disc(18, at(.60f), 5, .22f)
    }

    private fun palm(x: Int, base: Int, tall: Int, s: Float) {
        for (i in 0 until tall) box(x + i * i / (tall * 6), base - i, 2, 1, s)
        val tx = x + tall / 6
        val ty = base - tall
        for (i in 0 until 12) {
            val drop = i * i / 14
            for (side in listOf(-1, 1)) {
                box(tx + side * i, ty + drop, 1, 2, s)
                if (i < 9) box(tx + side * i, ty - 4 + i * i / 9, 1, 2, s)
            }
        }
        disc(tx, ty + 3, 1, s)
    }

    /** A riverside village: a hut, palms and a country boat. */
    private fun village() {
        val bank = at(.80f)
        disc(30, at(.63f), 10, .18f)
        land(.12f) { h * .75f + 2 * wave(it, 9f, 1f) }
        box(0, bank, w, h - bank, .3f)
        palm(88, bank, 38, .42f)
        palm(99, bank, 28, .42f)
        for (i in 0 until 11) box(62 - i, bank - 22 + i, 10 + i * 2, 1, .46f)
        box(56, bank - 11, 22, 12, .26f)
        box(64, bank - 8, 5, 9, .5f)
        val river = at(.84f)
        box(0, river, w, h - river, .08f)
        val r = Random(6)
        for (y in river + 2 until h step 3) repeat(4) { box(r.nextInt(w), y, 4 + r.nextInt(9), 1, .2f) }
        val y = at(.90f)
        for (i in 0 until 5) box(10 + i * 2, y + i, 44 - i * 4, 1, .52f)
        box(8, y - 2, 4, 2, .52f)
        box(52, y - 2, 4, 2, .52f)
        for (i in 0 until 7) box(24 - i / 2, y - 7 + i, 14 + i / 2 * 2, 1, .36f)
    }

    /** White lilies. On short screens the lowest leaves are cut off, so that the clock keeps its empty place. */
    private fun lily(shades: FloatArray) {
        val top = max(h - Lily.ROWS, at(.36f))
        Lily.read { x, y, n, shade -> if (shade != 0) box(x, top + y, n, 1, shades[shade]) }
    }

    private fun rickshaw(shades: FloatArray) {
        val top = max(h - Rickshaw.ROWS, at(.36f))
        Lily.read(Rickshaw.CELLS) { x, y, n, shade -> if (shade != 0) box(x, top + y, n, 1, shades[shade]) }
    }

    /** Inks for [rooftop]. On a dark colour the moon shines and the cat stays dark; on a light one the cat has the ink. */
    private class Roof(val halo: Float, val moon: Float, val spot: Float, val cat: Float, val far: Float, val farLit: Float, val roof: Float, val tile: Float, val edge: Float, val lit: Float)

    /** The cat of home on a roof, seen from behind, in front of a big moon. */
    private fun rooftop(k: Roof) {
        stars(46, .08f, .70f, 21, .3f)
        val ridge = at(.75f)
        val mx = 58
        val my = ridge - 29
        disc(mx, my, 36, k.halo)
        disc(mx, my, 31, k.moon)
        for ((x, y, r) in listOf(Triple(-14, -12, 5), Triple(12, -19, 3), Triple(19, -4, 4), Triple(-20, 6, 3), Triple(-5, -22, 2), Triple(16, 9, 2))) disc(mx + x, my + y, r, k.spot)
        // Houses far away.
        val r = Random(9)
        var x = -3
        while (x < w) {
            val bw = 13 + r.nextInt(8)
            val top = at(.80f) - r.nextInt(at(.05f).coerceAtLeast(1))
            for (i in 0 until bw) box(x + i, top - minOf(i, bw - 1 - i) * 2 / 3, 1, h, k.far)
            for (wy in top + 5 until h step 7) for (wx in x + 3 until x + bw - 3 step 5) if (r.nextInt(3) == 0) box(wx, wy, 2, 3, k.farLit)
            x += bw
        }
        // The roof, wider at each row, with its tiles.
        val eave = at(.93f)
        for (y in ridge until eave) {
            val d = y - ridge
            for (i in 30 - d * 3 / 5 until 88 + d * 3 / 5) {
                val across = (i + d / 5 * 4 + 400) % 8
                dot(i, y, if (d % 5 == 4 || across == 0 || (d % 5 == 3 && across == 7)) k.tile else k.roof)
            }
        }
        val out = (eave - ridge) * 3 / 5
        box(34 - out, eave + 3, 50 + out * 2, h, k.roof * .6f)
        for (wx in listOf(20, 46, 72)) for ((i, j) in listOf(0 to 0, 6 to 0, 0 to 6, 6 to 6)) box(wx + i, eave + 8 + j, 5, 5, k.lit)
        box(28 - out, eave, 62 + out * 2, 3, k.edge)
        box(27, ridge - 2, 64, 3, k.edge)
        // Chimney, and a small window in the roof.
        box(78, ridge - 13, 9, 11, k.roof)
        box(76, ridge - 15, 13, 3, k.edge)
        for (i in 0 until 9) box(38 - i, ridge + 6 + i, 2 * i + 2, 1, k.edge)
        box(31, ridge + 15, 16, 14, k.roof * .75f)
        for ((i, j) in listOf(0 to 0, 5 to 0, 0 to 5, 5 to 5)) box(34 + i, ridge + 17 + j, 4, 4, k.lit)
        for ((y, row) in CAT.withIndex()) for ((i, c) in row.withIndex()) if (c == '#') dot(mx - 16 + i, ridge - 31 + y, k.cat)
    }

    companion object {
        const val COLS = 108

        private val ROOF_DARK = Roof(.09f, .66f, .52f, 0f, .13f, .5f, .24f, .34f, .46f, .8f)
        /** Home has texts and icons on top, so there the moon and the cat are softer. */
        private val ROOF_DARK_HOME = Roof(.09f, .46f, .36f, 0f, .13f, .4f, .24f, .34f, .46f, .6f)
        private val ROOF_LIGHT = Roof(.07f, .17f, .25f, .9f, .16f, .02f, .44f, .56f, .66f, .04f)
        private val ROOF_LIGHT_HOME = Roof(.07f, .17f, .25f, .62f, .16f, .02f, .38f, .48f, .58f, .04f)

        /** The cat from behind; the last rows are its tail, hanging over the ridge. */
        private val CAT = listOf(
            "..........#........#....", "..........##......##....", "..........###....###....", "..........##########....", ".........############...",
            ".........############...", ".........############...", ".........############...", "..........##########....", "...........########.....",
            "..........##########....", ".........############...", "........##############..", ".......################.", ".......################.",
            "......##################", "......##################", "......##################", "......##################", "......##################",
            "......##################", "......##################", ".......################.", ".......################.", "........##############..",
            "........##############..", ".......################.", "....###################.", "...###################..", "..####..................",
            "..###...................", "..###...................", "..###...................", "..###...................", "..####..................",
            "...###...##.............", "...########.............", "....######..............",
        )

        /** Key and name of every picture, in the order they are offered. */
        val ALL = listOf(
            "lily" to R.string.wall_lily, "rooftop" to R.string.wall_rooftop, "rickshaw" to R.string.wall_rickshaw,
            "hills" to R.string.wall_hills, "mountains" to R.string.wall_mountains, "village" to R.string.wall_village,
            "sea" to R.string.wall_sea, "city" to R.string.wall_city, "forest" to R.string.wall_forest,
            "night" to R.string.wall_night, "rain" to R.string.wall_rain, "planet" to R.string.wall_planet,
        )

        /** Draws a picture as a tiny bitmap, one pixel per cell. [strength] thins the ink, so text stays easy to read on it. */
        fun bitmap(ui: Ui, name: String, rows: Int, strength: Float): Bitmap {
            val s = Scene(COLS, rows)
            when (name) {
                "hills" -> s.hills()
                "mountains" -> s.mountains()
                "village" -> s.village()
                "sea" -> s.sea()
                "city" -> s.city()
                "forest" -> s.forest()
                "night" -> s.night()
                "rain" -> s.rain()
                "planet" -> s.planet()
                "rickshaw" -> s.rickshaw(if (strength <= SceneGround.HOME) Rickshaw.HOME else Rickshaw.FULL)
                "rooftop" -> {
                    val faint = strength <= SceneGround.HOME
                    s.rooftop(if (ui.pal.dark) if (faint) ROOF_DARK_HOME else ROOF_DARK else if (faint) ROOF_LIGHT_HOME else ROOF_LIGHT)
                }
                "lily" -> {
                    val faint = strength <= SceneGround.HOME
                    s.lily(if (ui.pal.dark) if (faint) Lily.DARK_HOME else Lily.DARK else if (faint) Lily.LIGHT_HOME else Lily.LIGHT)
                }
            }
            val a = ui.pal.ground
            val b = ui.pal.ink
            // Neighbours mostly have the same ink, so a colour is only mixed where it changes. Home is drawn with this while it starts.
            val px = IntArray(s.cells.size)
            var ink = 0f
            var colour = Color.rgb(Color.red(a), Color.green(a), Color.blue(a))
            for (i in px.indices) {
                if (s.cells[i] != ink) {
                    ink = s.cells[i]
                    val k = ink * strength
                    fun c(f: (Int) -> Int) = (f(a) + (f(b) - f(a)) * k).roundToInt()
                    colour = Color.rgb(c(Color::red), c(Color::green), c(Color::blue))
                }
                px[i] = colour
            }
            return Bitmap.createBitmap(px, COLS, rows, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) }
        }
    }
}

/** A wallpaper behind a screen: the LCD ground with a picture in it. Keeps only the tiny bitmap in memory. */
class SceneGround(private val ui: Ui, private val name: String, private val strength: Float) : Drawable() {
    private val lcd = LcdGround(ui)
    private val paint = Paint().apply { isFilterBitmap = false }
    private var bmp: Bitmap? = null
    private val to = Rect()

    override fun onBoundsChange(b: Rect) {
        bmp = null
        if (b.isEmpty) return
        if (b.width() < Scene.COLS * 4) {
            // A small preview: shrink the whole picture smoothly instead.
            bmp = Scene.bitmap(ui, name, (b.height() * Scene.COLS / b.width()).coerceAtLeast(1), strength)
            paint.isFilterBitmap = true
            to.set(b)
            return
        }
        paint.isFilterBitmap = false
        // Cells are whole screen pixels, so every one is the same size; what does not fit is cut off at the side.
        val cell = ((b.width() + Scene.COLS - 1) / Scene.COLS).coerceAtLeast(1)
        val rows = (b.height() + cell - 1) / cell
        bmp = Scene.bitmap(ui, name, rows, strength)
        to.set(b.left, b.bottom - rows * cell, b.left + Scene.COLS * cell, b.bottom)
    }

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(bounds)
        if (bmp == null) canvas.drawColor(ui.pal.ground) // the picture itself covers everything
        bmp?.let { canvas.drawBitmap(it, null, to, paint) }
        lcd.grid(canvas)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    companion object {
        /** Home has text all over it, so its picture is much fainter than the lock screen's. */
        const val HOME = .47f
    }
}

/**
 * Gives the phone's own wallpaper the same look as home, for as long as this is the default launcher. Android shows
 * that wallpaper behind apps while they are swiped away and behind the recent apps screen, so without this an old
 * picture flashes up there. It follows home when its colour or picture changes, and goes back afterwards: to the photo
 * that was picked for it, or to the wallpaper the phone came with. (Android lets no app read the one that was there.)
 */
object PhoneWall {
    /** Counts the calls of [sync], so that of several quick ones only the last draws a picture. */
    @Volatile private var turn = 0

    fun isDefault(ctx: Context): Boolean {
        // From Android 11 on, looking up the home app does not work: other launchers are hidden, so the answer is always this one.
        if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java)?.let { return it.isRoleHeld(RoleManager.ROLE_HOME) }
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return ctx.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == ctx.packageName
    }

    /** The photo that comes back when this is no longer the launcher. */
    fun kept(ctx: Context) = File(ctx.filesDir, "own-wallpaper.jpg")

    /** The picture this launcher put on the lock screen is still there: nobody has changed it since. */
    fun ownsLock(prefs: Prefs, wm: WallpaperManager): Boolean {
        val id = lockId(wm)
        return id >= 0 && id.toLong() == prefs.number("lockWallId")
    }

    /** The lock screen's own picture, or -1 when it shows the same one as home. */
    fun lockId(wm: WallpaperManager): Int = try {
        wm.getWallpaperId(WallpaperManager.FLAG_LOCK)
    } catch (e: RuntimeException) {
        -1
    }

    /** Draws a picture and hands it to Android. Returns its number, or 0 if the phone refused. */
    fun put(wm: WallpaperManager, ui: Ui, name: String, strength: Float, w: Int, h: Int, which: Int): Int {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        SceneGround(ui, name, strength).apply { setBounds(0, 0, w, h) }.draw(Canvas(bmp))
        return wm.setBitmap(bmp, null, false, which).also { bmp.recycle() }
    }

    fun lockLook(prefs: Prefs, name: String) = "${prefs.lockColour ?: prefs.colour} $name"

    /** Brings the phone's wallpaper, and a lock screen picture of ours, in line with home. Someone's own picture there is never touched. */
    fun sync(act: HomeActivity) {
        val w = act.window.decorView.width
        val h = act.window.decorView.height
        if (w == 0 || h < w) return
        val prefs = act.prefs
        // For most people the phone's wallpapers are none of our business: then nothing is asked or started at all.
        if (!prefs.matchWall && prefs.number("lockWallId") <= 0 && !leaves(prefs)) return
        val ui = act.ui
        val home = prefs.text("homeWall").orEmpty()
        val look = "${prefs.colour} $home $w $h"
        val lock = prefs.text("lockWall")
        val lockNow = lock?.let { lockLook(prefs, it) }
        val ctx = act.applicationContext
        val mine = ++turn
        thread {
            synchronized(this) {
                if (mine != turn) return@synchronized
                val wm = WallpaperManager.getInstance(ctx)
                try {
                    if (lock != null && prefs.text("lockLook") != lockNow && ownsLock(prefs, wm)) {
                        val id = put(wm, prefs.lockColour?.let { Ui(ctx, prefs, it) } ?: ui, lock, 1f, w, h, WallpaperManager.FLAG_LOCK)
                        if (id != 0) {
                            prefs.put("lockWallId", id.toLong())
                            prefs.put("lockLook", lockNow)
                        }
                    }
                    settleLock(ctx, prefs, wm)
                    if (settle(ctx, prefs, wm, look) == Logic.WallStep.APPLY) {
                        val id = put(wm, ui, home, SceneGround.HOME, w, h, WallpaperManager.FLAG_SYSTEM)
                        if (id != 0) {
                            prefs.put("homeWallId", homeId(wm).takeIf { it > 0 }?.toLong() ?: id.toLong())
                            prefs.put("homeWallLook", look)
                        }
                    }
                } catch (e: Exception) {
                    // Not allowed on this phone: its wallpaper stays as it was.
                }
                WallJob.set(ctx, leaves(prefs))
            }
        }
    }

    /** Our picture on the lock screen leaves together with us. Then the lock screen shows the phone's own wallpaper again. */
    private fun settleLock(ctx: Context, prefs: Prefs, wm: WallpaperManager) {
        val watched = prefs.number("lockWatched") > 0
        if (!watched && prefs.number("lockWallId") <= 0) return
        val step = Logic.lockStep(isDefault(ctx), ownsLock(prefs, wm), watched)
        if (step == Logic.LockStep.TAKE_OFF) {
            wm.clear(WallpaperManager.FLAG_LOCK)
            prefs.put("lockWallId", 0L)
        }
        val now = step == Logic.LockStep.WATCH
        if (now != watched) prefs.put("lockWatched", if (now) 1L else 0L)
    }

    /** Something of ours is on the phone that has to go when this is no longer the launcher. */
    private fun leaves(prefs: Prefs) = prefs.number("homeWallId") > 0 || prefs.number("lockWatched") > 0

    private var glanced = 0L

    /** Something else woke the launcher while it was away: a chance to look before [WallJob] does. At most once a minute. */
    fun glance(ctx: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - glanced < 60_000 && glanced != 0L) return
        glanced = now
        if (leaves(Prefs(ctx))) thread { check(ctx) }
    }

    /** The same without a screen: only takes our pictures off when this is no longer the launcher. Not for the main thread. */
    fun check(ctx: Context) = synchronized(this) {
        val prefs = Prefs(ctx)
        try {
            val wm = WallpaperManager.getInstance(ctx)
            settle(ctx, prefs, wm, prefs.text("homeWallLook"))
            settleLock(ctx, prefs, wm)
        } catch (e: Exception) {
            // Tried again next time.
        }
        WallJob.set(ctx, leaves(prefs))
    }

    /** Newer Android knows itself which picture belongs to this phone. On older ones clear() would take the lock screen's picture away too. */
    private fun factory(wm: WallpaperManager) {
        if (Build.VERSION.SDK_INT >= 34) return wm.clear(WallpaperManager.FLAG_SYSTEM)
        val d = wm.getBuiltInDrawable(WallpaperManager.FLAG_SYSTEM)
        if (d == null || d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) return wm.clear(WallpaperManager.FLAG_SYSTEM)
        val bmp = Bitmap.createBitmap(d.intrinsicWidth, d.intrinsicHeight, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, bmp.width, bmp.height)
        d.draw(Canvas(bmp))
        wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
        bmp.recycle()
    }

    private fun homeId(wm: WallpaperManager): Int = wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)

    /** Decides, and does everything except drawing a new picture. */
    private fun settle(ctx: Context, prefs: Prefs, wm: WallpaperManager, look: String?): Logic.WallStep {
        val put = prefs.number("homeWallId")
        val step = Logic.wallStep(isDefault(ctx), prefs.matchWall, put > 0, put > 0 && homeId(wm).toLong() == put, prefs.text("homeWallLook") == look)
        when (step) {
            Logic.WallStep.GIVE_BACK -> {
                val own = kept(ctx)
                if (own.exists()) own.inputStream().use { wm.setStream(it, null, false, WallpaperManager.FLAG_SYSTEM) }
                else factory(wm)
                prefs.put("homeWallId", 0L)
            }
            Logic.WallStep.SWITCH_OFF -> {
                prefs.matchWall = false
                prefs.put("homeWallId", 0L)
            }
            Logic.WallStep.FORGET -> prefs.put("homeWallId", 0L)
            else -> {}
        }
        return step
    }

    /** Keeps a copy of a picked photo, upright and in the shape of the screen. Not for the main thread. */
    fun keep(ctx: Context, photo: Uri, w: Int, h: Int): Boolean = try {
        val whole = upright(ctx, photo, max(w, h))
        val m = Logic.middle(whole.width, whole.height, w, h)
        val part = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(part).drawBitmap(whole, Rect(m[0], m[1], m[0] + m[2], m[1] + m[3]), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        val new = File(ctx.filesDir, "own-wallpaper.new")
        new.outputStream().use { part.compress(Bitmap.CompressFormat.JPEG, 94, it) }
        new.renameTo(kept(ctx))
    } catch (e: Exception) {
        false
    } catch (e: OutOfMemoryError) {
        false
    }

    /** Reads a photo no larger than needed: its shorter side stays at least [need]. */
    private fun upright(ctx: Context, photo: Uri, need: Int): Bitmap {
        val from = ctx.contentResolver
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(from, photo)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSampleSize(max(1, minOf(info.size.width, info.size.height) / need))
        }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        from.openInputStream(photo)!!.use { BitmapFactory.decodeStream(it, null, size) }
        val opts = BitmapFactory.Options().apply { inSampleSize = max(1, minOf(size.outWidth, size.outHeight) / need) }
        val b = from.openInputStream(photo)!!.use { BitmapFactory.decodeStream(it, null, opts) }!!
        val turned = when (from.openInputStream(photo)!!.use { ExifInterface(it) }.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return b
        }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turned) }, true)
    }
}

/**
 * Pick a picture for home or for the lock screen. Home's is the launcher's own and changes at once.
 * The lock screen belongs to Android, so nothing happens there until its button is tapped.
 */
@SuppressLint("ViewConstructor")
class WallScreen(act: HomeActivity, private var forLock: Boolean = false) : Screen(act) {
    private val wm = WallpaperManager.getInstance(act)
    private val tabs = LinearLayout(act).apply { orientation = VERTICAL }
    private val grid = LinearLayout(act).apply { orientation = VERTICAL }
    private val foot = LinearLayout(act).apply { orientation = VERTICAL }
    private var picked = act.prefs.text("lockWall") ?: "hills"
    private var colour = act.prefs.lockColour
    /** The look of the pictures on this page: the lock screen can have a colour of its own. */
    private var shown = ui
    private var sure = false
    private var busy = false
    /** The question before the phone's own wallpaper is replaced, and that its photo is being picked now. */
    private var asks = false
    private var picking = false

    init {
        addView(ui.label(act, 40f, act.getString(R.string.wallpaper), bold = true), LayoutParams(MATCH, WRAP))
        addView(tabs, lp(MATCH, WRAP, top = 8f))
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        scroll.addView(grid, LayoutParams(MATCH, WRAP))
        addView(scroll, lp(MATCH, 0, 1f, top = 12f))
        addView(foot, LayoutParams(MATCH, WRAP))
        fill()
    }

    private fun fill() {
        tabs.removeAllViews()
        tabs.addView(segmented(act, ui, listOf("home" to act.getString(R.string.wall_home), "lock" to act.getString(R.string.wall_lock)), if (forLock) "lock" else "home") {
            forLock = it == "lock"
            sure = false
            asks = false
            fill()
        }, LayoutParams(MATCH, WRAP))
        shown = if (forLock && colour != null) Ui(act, act.prefs, colour!!) else ui
        if (forLock) colours()
        grid.removeAllViews()
        // Home starts with "None", which is how it was before any picture.
        val first = if (forLock) "plain" to R.string.wall_plain else "" to R.string.wall_none
        val current = if (forLock) picked else act.prefs.text("homeWall").orEmpty()
        for (line in (listOf(first) + Scene.ALL).chunked(3)) {
            val r = LinearLayout(act)
            for (i in 0 until 3) {
                val item = line.getOrNull(i)
                r.addView(if (item == null) Space(act) else tile(item.first, act.getString(item.second), item.first == current), lp(0, WRAP, 1f, left = if (i == 0) 0f else 10f))
            }
            grid.addView(r, lp(MATCH, WRAP, top = if (grid.childCount == 0) 0f else 10f))
        }
        footer()
    }

    /** The colour of the lock screen: the same as home, or one of its own. Like the picture, it waits for the button. */
    private fun colours() {
        val head = LinearLayout(act)
        head.addView(ui.label(act, 20f, act.getString(R.string.colour), ui.pal.mid), lp(0, WRAP, 1f))
        head.addView(ui.label(act, 20f, act.getString(COLOURS.firstOrNull { it.first == colour }?.second ?: R.string.wall_same), ui.pal.mid))
        tabs.addView(head, lp(MATCH, WRAP, top = 10f))
        val r = LinearLayout(act)
        for ((key, name) in listOf(null to R.string.wall_same) + COLOURS) {
            val on = key == colour
            val line = ui.px(if (on) 4f else 1f)
            val frame = LinearLayout(act).apply {
                setBackgroundColor(if (on) ui.pal.ink else ui.pal.mid)
                setPadding(line, line, line, line)
                contentDescription = act.getString(name)
                isSelected = on
                isFocusable = true
                setOnClickListener {
                    colour = key
                    fill()
                }
            }
            val pal = PALETTES[key] ?: ui.pal
            val inside = ui.label(act, 20f, if (key == null) act.getString(R.string.wall_home) else "", pal.ink)
            inside.gravity = Gravity.CENTER
            inside.setBackgroundColor(pal.ground)
            if (key == null) frame.addView(inside, LayoutParams(MATCH, MATCH))
            else {
                // The colour with a square of its ink in it.
                val dot = View(act).apply { setBackgroundColor(pal.ink) }
                frame.addView(LinearLayout(act).apply {
                    gravity = Gravity.CENTER
                    setBackgroundColor(pal.ground)
                    addView(dot, LayoutParams(ui.px(10f), ui.px(10f)))
                }, LayoutParams(MATCH, MATCH))
            }
            r.addView(frame, lp(0, ui.px(42f), if (key == null) 1.7f else 1f, left = if (key == null) 0f else 6f))
        }
        tabs.addView(r, lp(MATCH, WRAP, top = 6f))
    }

    private fun tile(key: String, name: String, on: Boolean): View {
        val box = LinearLayout(act).apply { orientation = VERTICAL }
        val line = ui.px(if (on) 4f else 1f)
        val frame = LinearLayout(act).apply {
            setBackgroundColor(if (on) ui.pal.ink else ui.pal.mid)
            setPadding(line, line, line, line)
        }
        val picture = View(act).apply { background = SceneGround(shown, key, if (forLock) 1f else SceneGround.HOME * 1.6f) }
        frame.addView(picture, LinearLayout.LayoutParams(MATCH, ui.px(176f) - 2 * line))
        box.addView(frame, LayoutParams(MATCH, WRAP))
        box.addView(ui.label(act, 20f, name, if (on) ui.pal.ink else ui.pal.mid, bold = on).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP, top = 4f))
        box.contentDescription = name
        box.isSelected = on
        box.isFocusable = true
        box.setOnClickListener {
            if (forLock) picked = key
            else {
                act.prefs.put("homeWall", key.ifEmpty { null })
                act.homeChanged()
            }
            fill()
        }
        return box
    }

    /** Set and remove, for the lock screen only: home changes as soon as a picture is tapped. */
    private fun footer() {
        foot.removeAllViews()
        fun note(text: Int) = foot.addView(para(ui.label(act, 20f, act.getString(text), ui.pal.mid)), lp(MATCH, WRAP, top = 10f, left = 0f))
        if (!forLock) {
            val on = act.prefs.matchWall
            val own = PhoneWall.kept(act).exists()
            note(if (asks) R.string.phone_wall_ask else if (!on) R.string.phone_wall_off else if (act.isDefaultLauncher()) (if (own) R.string.phone_wall_on_photo else R.string.phone_wall_on) else R.string.phone_wall_later)
            fun line(name: Int, value: Int?, tap: () -> Unit) {
                foot.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = if (foot.childCount == 1) 10f else 0f))
                val r = row(48f)
                r.addView(ui.label(act, 26f, act.getString(name), bold = true).also { fitTogether(it) }, lp(0, WRAP, 1f))
                if (value != null) r.addView(ui.label(act, 20f, act.getString(value), ui.pal.mid))
                ui.pressable(r)
                r.setOnClickListener { tap() }
                foot.addView(r, LayoutParams(MATCH, WRAP))
            }
            line(R.string.phone_wall, if (on) R.string.on else R.string.off) {
                if (on || own) match(!on)
                else {
                    asks = !asks
                    footer()
                }
            }
            if (asks) {
                line(R.string.phone_wall_photo, null) {
                    picking = true
                    act.pickPhoto()
                }
                line(R.string.phone_wall_without, null) { match(true) }
            }
            if (on) line(R.string.wall_back, if (own) R.string.wall_back_own else R.string.wall_back_factory) {
                if (own) {
                    PhoneWall.kept(act).delete()
                    footer()
                } else act.pickPhoto()
            }
            return
        }
        val now = PhoneWall.lockId(wm)
        val ours = PhoneWall.ownsLock(act.prefs, wm)
        note(
            when {
                sure -> R.string.wall_note_sure
                now < 0 -> R.string.wall_note_shared
                ours -> R.string.wall_note_ours
                else -> R.string.wall_note_own
            },
        )
        fun button(text: Int, tap: () -> Unit) {
            foot.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = if (foot.childCount == 1) 10f else 0f))
            val r = row(48f)
            r.addView(ui.label(act, 26f, act.getString(text), bold = true))
            ui.pressable(r)
            r.setOnClickListener { if (!busy) tap() }
            foot.addView(r, LayoutParams(MATCH, WRAP))
        }
        button(R.string.wall_set) { set() }
        if (now >= 0) button(if (sure) R.string.wall_remove_sure else R.string.wall_remove) {
            // A picture this launcher is not known to have set takes a second tap: it may be the person's own.
            if (ours || sure) remove() else {
                sure = true
                footer()
            }
        }
    }

    private fun match(on: Boolean) {
        asks = false
        picking = false
        act.prefs.matchWall = on
        PhoneWall.sync(act)
        footer()
    }

    /** A photo to come back to was picked, or could not be read. */
    fun picked(ok: Boolean) {
        if (ok && picking && asks) return match(true)
        picking = false
        if (!ok) Toast.makeText(act, R.string.wall_photo_failed, Toast.LENGTH_SHORT).show()
        if (!forLock) footer()
    }

    private fun set() {
        val d = act.window.decorView
        val w = d.width
        val h = d.height
        val name = picked
        val own = colour
        val look = shown
        work(R.string.wall_done) {
            // Only the lock screen: the phone's own picture stays, which is what Remove goes back to.
            val id = PhoneWall.put(wm, look, name, 1f, w, h, WallpaperManager.FLAG_LOCK)
            if (id != 0) {
                act.prefs.put("lockWall", name)
                act.prefs.lockColour = own
                act.prefs.put("lockLook", PhoneWall.lockLook(act.prefs, name))
                act.prefs.put("lockWallId", id.toLong())
            }
            id != 0
        }
    }

    private fun remove() = work(R.string.wall_removed) {
        wm.clear(WallpaperManager.FLAG_LOCK)
        act.prefs.put("lockWallId", 0L)
        true
    }

    private fun work(done: Int, job: () -> Boolean) {
        busy = true
        val app = act.applicationContext
        thread {
            val ok = try {
                job()
            } catch (e: Exception) {
                false
            }
            act.runOnUiThread {
                busy = false
                sure = false
                Toast.makeText(app, if (ok) done else R.string.wall_failed, Toast.LENGTH_SHORT).show()
                footer()
            }
        }
    }
}
