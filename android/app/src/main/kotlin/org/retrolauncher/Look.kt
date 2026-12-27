package org.retrolauncher

import android.content.Context
import android.content.SharedPreferences
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread
import kotlin.math.min
import kotlin.math.roundToInt

class Palette(val ground: Int, val ink: Int, val mid: Int, val ghost: Int, val line: Int, val dark: Boolean)

/** [k] scales text so every font fills about the same space. */
class FontSpec(val file: String, val boldFile: String?, val k: Float)

val PALETTES: Map<String, Palette> = mapOf(
    "green" to Palette(0xFFC3CCAA.toInt(), 0xFF1C2416.toInt(), 0xFF4A563E.toInt(), 0x171C2416, 0x3D1C2416, false),
    "paper" to Palette(0xFFE4E8EA.toInt(), 0xFF14181B.toInt(), 0xFF4E575C.toInt(), 0x1414181B, 0x3814181B, false),
    "cream" to Palette(0xFFEDD79B.toInt(), 0xFF2B210C.toInt(), 0xFF65501F.toInt(), 0x142B210C, 0x382B210C, false),
    "pink" to Palette(0xFFF0BAC8.toInt(), 0xFF33101D.toInt(), 0xFF73324A.toInt(), 0x1433101D, 0x3833101D, false),
    "night" to Palette(0xFF1D211B.toInt(), 0xFFC3CCAA.toInt(), 0xFF8F987C.toInt(), 0x17C3CCAA, 0x42C3CCAA, true),
    "navy" to Palette(0xFF111B30.toInt(), 0xFFD3DFF0.toInt(), 0xFFA3B2CC.toInt(), 0x17D3DFF0, 0x42D3DFF0, true),
)

/** The colours and their names, in the order they are offered. */
val COLOURS = listOf(
    "green" to R.string.green, "paper" to R.string.paper, "cream" to R.string.cream, "pink" to R.string.pink, "night" to R.string.night, "navy" to R.string.navy,
)

private const val LCD_BOLD = "handjet_600.ttf"

val FONTS: Map<String, FontSpec> = mapOf(
    // Handjet is made as one file with every weight in it. Working two out at each start took Android a quarter of
    // the whole start, so these are its weights 500 and 600 as plain files (fontTools, varLib.instancer).
    "lcd" to FontSpec("handjet_500.ttf", LCD_BOLD, 1f),
    "pixel" to FontSpec("jersey15.ttf", null, .9f),
    "dot" to FontSpec("dotgothic16.ttf", null, .76f),
    "type" to FontSpec("spacemono.ttf", "spacemono_bold.ttf", .62f),
)

/** A saved list of app keys. It is asked for once per app row, so it is only taken apart again when the saved text is another one. */
class SavedList {
    private var last: Pair<String?, List<String>> = null to emptyList()

    fun of(now: String?): List<String> {
        val was = last
        if (now === was.first) return was.second
        return now?.split('\n')?.filter { it.isNotEmpty() }.orEmpty().also { last = now to it }
    }
}

class Prefs(ctx: Context) {
    private val focusList = SavedList()
    private val pausedList = SavedList()
    private val sp: SharedPreferences = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    init {
        // The wallpaper "blocks" is gone; whoever had it gets the one that took its place.
        for (key in arrayOf("homeWall", "lockWall")) if (sp.getString(key, null) == "blocks") sp.edit().putString(key, "rickshaw").apply()
    }

    var colour: String
        get() = sp.getString("colour", "green") ?: "green"
        set(v) = sp.edit().putString("colour", v).apply()
    var font: String
        get() = sp.getString("font", "lcd") ?: "lcd"
        set(v) = sp.edit().putString("font", v).apply()
    var clock24: Boolean
        get() = sp.getBoolean("clock24", false)
        set(v) = sp.edit().putBoolean("clock24", v).apply()

    /** How the clock on home is drawn, one of ClockView.DESIGNS. */
    var clockDesign: String
        get() = sp.getString("clockDesign", "lcd") ?: "lcd"
        set(v) = sp.edit().putString("clockDesign", v).apply()

    var layout: String
        get() = sp.getString("layout", "dashboard") ?: "dashboard"
        set(v) = sp.edit().putString("layout", v).apply()

    /** Focus: while it is on, the picked apps ask for a code before they open. */
    var focusOn: Boolean
        get() = sp.getBoolean("focusOn", false)
        set(v) = sp.edit().putBoolean("focusOn", v).apply()
    var focusCode: Boolean
        get() = sp.getBoolean("focusCode", true)
        set(v) = sp.edit().putBoolean("focusCode", v).apply()
    var focusApps: List<String>
        get() = focusList.of(sp.getString("focusApps", null))
        set(v) = sp.edit().putString("focusApps", v.joinToString("\n")).apply()

    /** Apps paused by hand from their menu. They stay paused until they are unpaused. */
    var pausedApps: List<String>
        get() = pausedList.of(sp.getString("pausedApps", null))
        set(v) = sp.edit().putString("pausedApps", v.joinToString("\n")).apply()

    /**
     * The phone's own wallpaper looks like home for as long as this is the default launcher. Off until it is asked for,
     * because the old wallpaper cannot be saved. It used to start by itself: where it did, it stays on.
     */
    var matchWall: Boolean
        get() = sp.getBoolean("matchWall", number("homeWallId") > 0)
        set(v) = sp.edit().putBoolean("matchWall", v).apply()

    /** The colour of the lock screen's picture, or null for the same as home. */
    var lockColour: String?
        get() = sp.getString("lockColour", null)?.takeIf { it in PALETTES }
        set(v) = sp.edit().putString("lockColour", v).apply()

    /** The small gear on home that opens Setup. Without it, Setup is in All apps. */
    var showGear: Boolean
        get() = sp.getBoolean("showGear", true)
        set(v) = sp.edit().putBoolean("showGear", v).apply()

    /** The distance beside the steps. */
    var showKm: Boolean
        get() = sp.getBoolean("showKm", true)
        set(v) = sp.edit().putBoolean("showKm", v).apply()

    /** Google's suggestions while typing in the search bar. Off by default: they send what is typed to Google. */
    var suggest: Boolean
        get() = sp.getBoolean("suggest", false)
        set(v) = sp.edit().putBoolean("suggest", v).apply()

    /** The bar at the top: "auto", "pixo" for the launcher's own, or "phone" for the phone's. */
    var topBar: String
        get() = sp.getString("topBar", "auto") ?: "auto"
        set(v) = sp.edit().putString("topBar", v).apply()

    /** The animations that are switched off. The off ones are saved, so an animation added later starts switched on. */
    var movesOff: Set<Moves>
        get() = Moves.off(sp.getString("movesOff", null), sp.getBoolean("weatherMoves", true))
        set(v) = sp.edit().putString("movesOff", v.joinToString(",") { it.key }).apply()

    /** The small pictures on home also move in battery saver. */
    var saverMoves: Boolean
        get() = sp.getBoolean("saverMoves", false)
        set(v) = sp.edit().putBoolean("saverMoves", v).apply()

    /** The picture beside the music buttons: a cassette ("tape") or moving "bars". */
    var musicLook: String
        get() = if (sp.getString("musicLook", null) == "bars") "bars" else "tape"
        set(v) = sp.edit().putString("musicLook", v).apply()

    fun moves(m: Moves): Boolean = m !in movesOff

    /** The cat on home; off, it is gone until it is switched on again. */
    var catHome: Boolean
        get() = sp.getBoolean("catHome", true)
        set(v) = sp.edit().putBoolean("catHome", v).apply()

    /** What the cat does: [Cat.ALL], or the name of the one thing it always does. */
    var catShows: String
        get() = sp.getString("catShows", null)?.takeIf { it == Cat.STORY || it in Cat.CHOICES } ?: Cat.ALL
        set(v) = sp.edit().putString("catShows", v).apply()

    /** Icons in the All apps list. Off by default: the list is plain text, and only home has icons. */
    var listIcons: Boolean
        get() = sp.getBoolean("listIcons", false)
        set(v) = sp.edit().putBoolean("listIcons", v).apply()

    fun text(key: String): String? = sp.getString(key, null)
    fun number(key: String): Long = sp.getLong(key, 0)
    fun put(key: String, value: String?) = sp.edit().putString(key, value).apply()
    fun put(key: String, value: Long) = sp.edit().putLong(key, value).apply()

    /** App keys shown on the home screen, in order. Null until the first defaults are chosen. */
    var favourites: List<String>?
        get() = sp.getString("favourites", null)?.split('\n')?.filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("favourites", v?.joinToString("\n")).apply()
}

/**
 * Sizes, colours and fonts for one screen size. All sizes in the code are
 * "design pixels": the design was drawn 390 wide, and [s] scales it to the phone.
 */
class Ui(ctx: Context, prefs: Prefs, colour: String = prefs.colour) {
    val pal: Palette = PALETTES[colour] ?: PALETTES.getValue("green")
    val font: FontSpec = FONTS[prefs.font] ?: FONTS.getValue("lcd")
    val s: Float
    val widthPx: Int
    /** The person's own size choice for the top strip and for app icons. */
    val topScale: Float = Logic.scale(prefs.text("topSize"))
    val iconScale: Float = Logic.scale(prefs.text("iconSize"))
    private val textScale: Float
    val regular: Typeface
    val bold: Typeface
    val digits: Typeface by lazy { face(ctx.assets, DIGITS) }
    val lcdBold: Typeface by lazy { face(ctx.assets, LCD_BOLD) }

    init {
        val dm = ctx.resources.displayMetrics
        widthPx = dm.widthPixels
        s = min(dm.widthPixels / 390f, dm.heightPixels / 760f)
        // Follow the phone's text size setting, within what the layout can hold.
        textScale = font.k * ctx.resources.configuration.fontScale.coerceIn(.85f, 1.25f)
        val am = ctx.assets
        regular = face(am, font.file)
        bold = if (font.boldFile != null) face(am, font.boldFile) else regular
    }

    /** Text size in screen pixels for a design size, including the font's own scale. */
    fun textPx(size: Float): Float = size * s * textScale

    fun px(v: Float): Int = if (v == 0f) 0 else (v * s).roundToInt().coerceAtLeast(1)

    /** Extra side space on wide screens, so the content stays 390 design pixels wide. */
    val side: Int get() = ((widthPx - 390f * s) / 2f).roundToInt().coerceAtLeast(0)

    fun label(ctx: Context, size: Float, text: CharSequence = "", color: Int = pal.ink, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * s * textScale)
            typeface = if (bold) this@Ui.bold else regular
            setTextColor(color)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            this.text = text
        }

    /** Gives a row a quiet pressed state. */
    fun pressable(v: View) {
        v.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(pal.ghost))
            addState(intArrayOf(android.R.attr.state_focused), ColorDrawable(pal.ghost))
        }
        v.isClickable = true
        v.isFocusable = true
    }

    companion object {
        private const val DIGITS = "dseg7.ttf"
        private val cache = ConcurrentHashMap<String, FutureTask<Typeface>>()

        /** Each file is read once. Whoever asks while another thread is still reading it waits for that one. */
        private fun face(am: AssetManager, file: String): Typeface {
            val task = cache.getOrPut(file) {
                FutureTask {
                    try {
                        Typeface.Builder(am, "fonts/$file").build() ?: Typeface.MONOSPACE
                    } catch (e: RuntimeException) {
                        Typeface.MONOSPACE
                    }
                }
            }
            task.run()
            return task.get()
        }

        /** At the start: reads the other fonts beside the main thread, which begins with the regular one. */
        fun warm(ctx: Context, prefs: Prefs) {
            val am = ctx.applicationContext.assets
            for (file in setOfNotNull((FONTS[prefs.font] ?: FONTS.getValue("lcd")).boldFile, LCD_BOLD, DIGITS)) {
                if (!cache.containsKey(file)) thread(name = "font") { face(am, file) }
            }
        }
    }
}

/** The LCD ground: a flat colour with a very faint pixel grid. Drawn once per frame, no bitmaps of screen size. */
class LcdGround(ui: Ui) : Drawable() {
    private val ground = ui.pal.ground
    private val cell = ui.px(3f).coerceAtLeast(2)
    /** Colour and grid in one tile, so the whole screen is painted once and not twice. */
    private val full by lazy { tile(ground) }
    private val lines by lazy { tile(0) }

    private fun tile(under: Int): Paint {
        val bmp = Bitmap.createBitmap(cell, cell, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(under)
        val line = Paint().apply { color = 0x09000000 }
        val t = (cell / 3).coerceAtLeast(1).toFloat()
        c.drawRect(0f, 0f, cell.toFloat(), t, line)
        c.drawRect(0f, t, t, cell.toFloat(), line)
        return Paint().apply { shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }

    override fun draw(canvas: Canvas) = canvas.drawPaint(full)

    /** Only the faint grid, for laying over a picture. */
    fun grid(canvas: Canvas) = canvas.drawPaint(lines)

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
