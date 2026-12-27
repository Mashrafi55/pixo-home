package org.retrolauncher

import android.Manifest
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.health.connect.AggregateRecordsRequest
import android.health.connect.AggregateRecordsResponse
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.StepsRecord
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.OutcomeReceiver
import android.os.Process
import android.os.SystemClock
import android.os.ext.SdkExtensions
import android.provider.CalendarContract
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import android.util.Log
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.json.JSONObject

private val main = Handler(Looper.getMainLooper())

// ---------------------------------------------------------------- weather

class WeatherData(
    val temp: Int,
    val feels: Int,
    val code: Int,
    val day: Boolean,
    val tomorrowTemp: Int,
    val tomorrowCode: Int,
    val at: Long,
    /** Today's highest and lowest temperature; null in a copy saved by an older version. */
    val high: Int? = null,
    val low: Int? = null,
)

class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

/**
 * Weather from Open-Meteo (no account, no key). There is no background job:
 * it is fetched only when the home screen is shown and the saved copy is
 * more than an hour old, so a phone that stays in a pocket makes no requests.
 */
object Weather {
    private const val FRESH_MS = 60 * 60 * 1000L
    private const val RETRY_MS = 15 * 60 * 1000L
    private var busy = false

    fun cached(prefs: Prefs): WeatherData? {
        val p = prefs.text("weather")?.split('|') ?: return null
        if (p.size != 7 && p.size != 9) return null
        return try {
            WeatherData(p[0].toInt(), p[1].toInt(), p[2].toInt(), p[3] == "1", p[4].toInt(), p[5].toInt(), p[6].toLong(), p.getOrNull(7)?.toInt(), p.getOrNull(8)?.toInt())
        } catch (e: NumberFormatException) {
            null
        }
    }

    fun hasPlace(prefs: Prefs): Boolean = prefs.text("placeLat") != null

    fun setPlace(prefs: Prefs, place: Place) {
        prefs.put("placeName", place.name)
        prefs.put("placeLat", place.lat.toString())
        prefs.put("placeLon", place.lon.toString())
        prefs.put("weather", null)
        prefs.put("weatherTried", 0L)
    }

    /**
     * With "use my location" on: checks where the phone is, at most once an hour, and moves the
     * weather place if it has changed. [force] checks now and always answers; [fail] is called
     * when the phone could not say where it is.
     */
    fun follow(ctx: Context, prefs: Prefs, force: Boolean, fail: () -> Unit = {}, done: () -> Unit) {
        if (prefs.text("placeAuto") != "1" || !Where.allowed(ctx)) return
        val now = System.currentTimeMillis()
        if (!force && now - prefs.number("whereTried") < FRESH_MS) return
        prefs.put("whereTried", now)
        val app = ctx.applicationContext
        val exact = Where.exact(app, prefs)
        Where.find(app, exact, force) { loc ->
            if (loc == null) {
                fail()
                return@find
            }
            val lat = Logic.roundCoord(loc.latitude)
            val lon = Logic.roundCoord(loc.longitude)
            val same = !force && lat.toString() == prefs.text("placeLat") && lon.toString() == prefs.text("placeLon")
            // The same place needs nothing, unless its name could not be found last time.
            if (same && prefs.text("placeName") != app.getString(R.string.my_location)) return@find
            // The weather gets the rounded place. For the name of an area that is too rough: it may be the one next door.
            Where.name(app, if (exact) loc.latitude else lat, if (exact) loc.longitude else lon, exact) { name ->
                if (same && name == null) return@name
                setPlace(prefs, Place(name ?: app.getString(R.string.my_location), "", lat, lon))
                done()
            }
        }
    }

    /** Fetches if needed, then calls [done] on the main thread when new data was saved. */
    fun refresh(prefs: Prefs, done: () -> Unit) {
        val lat = prefs.text("placeLat") ?: return
        val lon = prefs.text("placeLon") ?: return
        val now = System.currentTimeMillis()
        // After midnight "today" and "tomorrow" have moved on, so yesterday's copy is old however new it is.
        val fresh = cached(prefs)?.let { it.high != null && now - it.at < FRESH_MS && Blocks.startOfDay(it.at) == Blocks.startOfDay(now) } ?: false
        if (busy || fresh || now - prefs.number("weatherTried") < RETRY_MS) return
        busy = true
        prefs.put("weatherTried", now)
        Thread({
            val data = try {
                val j = JSONObject(
                    get(
                        "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                            "&current=temperature_2m,apparent_temperature,weather_code,is_day" +
                            "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=2",
                    ),
                )
                val c = j.getJSONObject("current")
                val d = j.getJSONObject("daily")
                WeatherData(
                    Math.round(c.getDouble("temperature_2m")).toInt(),
                    Math.round(c.getDouble("apparent_temperature")).toInt(),
                    c.getInt("weather_code"),
                    c.getInt("is_day") == 1,
                    Math.round(d.getJSONArray("temperature_2m_max").getDouble(1)).toInt(),
                    d.getJSONArray("weather_code").getInt(1),
                    System.currentTimeMillis(),
                    Math.round(d.getJSONArray("temperature_2m_max").getDouble(0)).toInt(),
                    Math.round(d.getJSONArray("temperature_2m_min").getDouble(0)).toInt(),
                )
            } catch (e: Exception) {
                null
            }
            main.post {
                busy = false
                if (data != null) {
                    prefs.put("weather", listOf(data.temp, data.feels, data.code, if (data.day) 1 else 0, data.tomorrowTemp, data.tomorrowCode, data.at, data.high, data.low).joinToString("|"))
                    done()
                }
            }
        }, "weather").start()
    }

    /** Looks up places by name. [done] gets null when the lookup failed. */
    fun search(name: String, done: (List<Place>?) -> Unit) {
        Thread({
            val found = try {
                val j = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=6&language=en&format=json&name=" + URLEncoder.encode(name, "UTF-8")))
                val a = j.optJSONArray("results")
                val out = ArrayList<Place>()
                if (a != null) for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val detail = listOf(o.optString("admin1"), o.optString("country")).filter { it.isNotEmpty() }.joinToString(", ")
                    out.add(Place(o.getString("name"), detail, o.getDouble("latitude"), o.getDouble("longitude")))
                }
                out
            } catch (e: Exception) {
                null
            }
            main.post { done(found) }
        }, "places").start()
    }

    /** HTTPS only, short timeouts, and a size limit so a bad reply cannot fill memory. */
    fun get(url: String, wait: Int = 8000): String {
        val c = URL(url).openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = wait
            c.readTimeout = wait
            c.instanceFollowRedirects = false
            c.setRequestProperty("Accept", "application/json")
            if (c.responseCode != 200) throw java.io.IOException("HTTP " + c.responseCode)
            val bytes = c.inputStream.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > 64 * 1024) throw java.io.IOException("reply too large")
                }
                buf.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }
}

// ---------------------------------------------------------------- home blocks

/** What the info blocks show. A null title with granted permission means "nothing found". */
class HomeData {
    var calendarAllowed = false
    var eventTitle: String? = null
    var eventTime = 0L
    var eventAllDay = false
    var holidayTitle: String? = null
    var holidayTime = 0L
    /** Days of this month that are holidays, for the month calendar. */
    var holidayDays: Set<Int> = emptySet()
    /** The next few things from the calendar, events and holidays together. */
    var upcoming: List<Upcoming> = emptyList()
    /** False for the empty one that home starts with. */
    var loaded = false
    var usageAllowed = false
    /** Minutes per day for the last seven days; the last entry is today. */
    var screenDays = IntArray(7)
}

class Upcoming(val title: String, val time: Long, val allDay: Boolean)

object Blocks {
    private const val LEAD = 3 * 60 * 60 * 1000L
    private const val DAY = 24 * 60 * 60 * 1000L

    fun calendarAllowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun stepsAllowed(ctx: Context) =
        Build.VERSION.SDK_INT < 29 || ctx.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    fun usageAllowed(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Reads the calendar and screen time (only the ones asked for) on a background thread, then calls [done] on the main thread. */
    fun load(ctx: Context, calendar: Boolean, screen: Boolean, done: (HomeData) -> Unit) {
        val app = ctx.applicationContext
        Thread({
            val d = HomeData()
            d.loaded = true
            try {
                d.calendarAllowed = calendarAllowed(app)
                if (d.calendarAllowed && calendar) calendar(app, d)
            } catch (e: RuntimeException) {
                // A broken calendar provider must not break the home screen.
                Log.w("RetroLauncher", "calendar", e)
            }
            try {
                d.usageAllowed = usageAllowed(app)
                if (d.usageAllowed && screen) screenTime(app, d)
            } catch (e: RuntimeException) {
                Log.w("RetroLauncher", "screen time", e)
            }
            main.post { done(d) }
        }, "blocks").start()
    }

    /** Midnight today, local time. */
    fun startOfDay(now: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun calendar(ctx: Context, d: HomeData) {
        val now = System.currentTimeMillis()
        val today = startOfDay(now)
        val month = Calendar.getInstance().apply {
            timeInMillis = today
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val monthStart = month.timeInMillis
        month.add(Calendar.MONTH, 1)
        val monthEnd = month.timeInMillis
        val b: Uri.Builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(b, monthStart)
        ContentUris.appendId(b, today + 60 * DAY)
        val cols = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
        )
        val days = HashSet<Int>()
        val upcoming = ArrayList<Upcoming>()
        val day = Calendar.getInstance()
        ctx.contentResolver.query(b.build(), cols, CalendarContract.Instances.VISIBLE + "=1", null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
            var seen = 0
            while (c.moveToNext() && seen++ < 500) {
                val title = c.getString(0)?.trim().orEmpty()
                if (title.isEmpty()) continue
                val allDay = c.getInt(2) == 1
                // All-day events are stored as midnight in UTC; move them to local midnight.
                val begin = if (allDay) localMidnight(c.getLong(1)) else c.getLong(1)
                val holiday = c.getString(3).orEmpty().contains("holiday", ignoreCase = true)
                if (holiday && begin >= monthStart && begin < monthEnd) {
                    day.timeInMillis = begin
                    days.add(day.get(Calendar.DAY_OF_MONTH))
                }
                val ahead = if (allDay) begin >= today else begin > now
                if (!ahead) continue
                // More than are shown: some may already be in another block.
                if (upcoming.size < 12 && begin < today + 30 * DAY) upcoming.add(Upcoming(title, begin, allDay))
                if (holiday) {
                    if (d.holidayTitle == null) {
                        d.holidayTitle = title
                        d.holidayTime = begin
                    }
                } else if (d.eventTitle == null && begin < today + 30 * DAY) {
                    d.eventTitle = title
                    d.eventTime = begin
                    d.eventAllDay = allDay
                }
            }
        }
        d.holidayDays = days
        d.upcoming = upcoming
    }

    private fun localMidnight(utcMidnight: Long): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMidnight }
        return Calendar.getInstance().apply {
            clear()
            set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    /**
     * Counted from the moments apps came to the front and left the screen. Android's own daily totals are no use here: its "days"
     * start whenever it likes, on some phones in the middle of the morning. Past days are counted once and then kept.
     */
    private fun screenTime(ctx: Context, d: HomeData) {
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val prefs = Prefs(ctx)
        val now = System.currentTimeMillis()
        val days = LongArray(8)
        val day = Calendar.getInstance().apply {
            timeInMillis = startOfDay(now)
            add(Calendar.DAY_OF_YEAR, -6)
        }
        for (i in 0..7) {
            days[i] = day.timeInMillis
            day.add(Calendar.DAY_OF_YEAR, 1)
        }
        val known = Logic.parseDays(prefs.text("pastScreenTime"))
        val first = (0..5).firstOrNull { days[it] !in known } ?: 6
        // A little earlier, for an app that was already open at midnight.
        val events = usm.queryEvents(days[first] - LEAD, now) ?: return
        val count = Logic.ScreenCount(days, counted(ctx), if (Build.VERSION.SDK_INT >= 29) 23 else 2)
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) count.add(e.timeStamp, e.eventType, e.packageName, e.className)
        count.end(now)
        d.screenDays = IntArray(7) { if (it < first) known.getValue(days[it]) else (count.ms[it] / 60000L).toInt() }
        val past = (0..5).associate { days[it] to d.screenDays[it] }
        if (past != known) prefs.put("pastScreenTime", Logic.formatDays(past))
    }

    /**
     * As in Digital Wellbeing: apps with an icon, but not the home app in use, which is this one. A maker's own launcher
     * with an icon counts, as it does there.
     */
    private fun counted(ctx: Context): Set<String> =
        ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .mapTo(HashSet()) { it.activityInfo.packageName } - ctx.packageName
}

// ---------------------------------------------------------------- steps

/**
 * Android's own store for health data. From Android 14 on it counts steps by itself, all day, as soon as one app
 * may read them, so nothing of the launcher has to keep running. Only today's total is asked for.
 */
object Health {
    const val PERMISSION = "android.permission.health.READ_STEPS"

    /** The first Android 14 update in which Health Connect counts steps itself. */
    private const val COUNTS_STEPS = 20

    val possible: Boolean = Build.VERSION.SDK_INT >= 34 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= COUNTS_STEPS

    fun allowed(ctx: Context) = possible && ctx.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Gives today's steps on the main thread, or null when there are none yet or Health Connect did not answer. */
    @TargetApi(34)
    fun read(ctx: Context, done: (Int?) -> Unit) {
        try {
            val health = ctx.getSystemService(HealthConnectManager::class.java) ?: return done(null)
            val today = TimeInstantRangeFilter.Builder().setStartTime(Instant.ofEpochMilli(Blocks.startOfDay())).setEndTime(Instant.now()).build()
            val ask = AggregateRecordsRequest.Builder<Long>(today).addAggregationType(StepsRecord.STEPS_COUNT_TOTAL).build()
            health.aggregate(ask, ctx.mainExecutor, object : OutcomeReceiver<AggregateRecordsResponse<Long>, HealthConnectException> {
                override fun onResult(result: AggregateRecordsResponse<Long>) = done(result.get(StepsRecord.STEPS_COUNT_TOTAL)?.toInt())
                override fun onError(error: HealthConnectException) = done(null)
            })
        } catch (e: RuntimeException) {
            done(null)
        }
    }
}

/** Many phones are set to American English far away from America, so the SIM card's country goes before the language's. */
fun countryOf(ctx: Context): String {
    val sim = (ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)?.simCountryIso
    return if (sim.isNullOrEmpty()) Locale.getDefault().country else sim
}

/**
 * Today's steps, and whether the person is walking right now. It listens to the phone's step sensors only between
 * [start] and [stop], that is while home can be seen. [changed] is called when the count or the walking changes.
 */
class Steps(ctx: Context, private val prefs: Prefs, private val changed: () -> Unit) {
    private val ctx = ctx.applicationContext
    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val counter: Sensor? = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val detector: Sensor? = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val motion: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var shake = Logic.Shake()
    private val boot = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1)
    // The counter may be ten seconds behind, the detector two.
    private val walk = if (detector != null) Logic.Walk() else Logic.Walk(10_000, 10_000)
    private var on = false
    private var settled = false
    private var lastValue: Long? = null
    private var asked = 0

    val count: Int? get() = day.shown

    /** False only for the first moment, while the count is still being asked for. */
    val ready: Boolean get() = day.shown != null || settled
    var walking = false
        private set

    fun start(watchWalk: Boolean) {
        stop()
        if (counter == null || !Blocks.stepsAllowed(ctx)) return
        on = true
        settled = false
        lastValue = null
        shake = Logic.Shake()
        waiting.clear()
        sensors.execute {
            sm.registerListener(counting, counter, SensorManager.SENSOR_DELAY_NORMAL, main)
            // Handed over once a second in one go, so the processor hardly notices.
            motion?.let { sm.registerListener(moving, it, MOTION_US, MOTION_LATE_US, main) }
            if (watchWalk) sm.registerListener(stepping, detector ?: counter, SensorManager.SENSOR_DELAY_NORMAL, main)
        }
        main.postDelayed(settle, SETTLE_MS)
        refresh()
    }

    fun stop() {
        if (!on) return
        on = false
        asked++
        sensors.execute {
            sm.unregisterListener(counting)
            sm.unregisterListener(stepping)
            sm.unregisterListener(moving)
        }
        main.removeCallbacks(judge)
        while (waiting.isNotEmpty()) judge.run()
        main.removeCallbacks(settle)
        main.removeCallbacks(rest)
        if (!settled) lastValue?.let { take(it) } // home was seen only for a moment
        walking = false
    }

    /** Asks Health Connect again; once a minute is as often as it learns something new. */
    fun refresh() {
        if (!on || !Health.allowed(ctx)) return
        if (prefs.number("healthDay") == 0L) prefs.put("healthDay", today().toLong())
        val n = ++asked
        Health.read(ctx) {
            if (n != asked) return@read
            silent = it == null
            if (it != null) day.health(today(), it, System.currentTimeMillis(), firstDay())
            else lastValue?.let { v -> if (settled) take(v) }
            changed()
        }
    }

    private fun firstDay() = prefs.number("healthDay") == today().toLong()

    /** The first value can be one the sensor kept from its last use, so the newest of the first moment is taken. */
    private val settle = Runnable {
        settled = true
        val value = lastValue
        if (value != null) take(value)
        // After a restart the sensor says nothing until the next step. Only shown: the restart is counted with its first value.
        else Logic.stepsBefore(prefs.text("steps"), today())?.let { day.sensor(today(), it, System.currentTimeMillis(), silent || !Health.allowed(ctx), firstDay(), shaken()) }
        changed()
    }

    private val counting = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!on) return
            val value = event.values[0].toLong()
            val at = event.timestamp / 1_000_000
            if (settled) {
                // The movement of the last second is still on its way, so these steps are judged a moment later.
                waiting.addLast(Fresh(value, lastValue ?: value, maxOf(lastAt, at - SPAN_MS), at))
                main.postDelayed(judge, JUDGE_MS)
            }
            lastValue = value
            lastAt = at
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private class Fresh(val value: Long, val before: Long, val from: Long, val to: Long)

    private val waiting = ArrayDeque<Fresh>()
    private var lastAt = 0L

    /** Counts the oldest new steps, or notes them as shaken. */
    private val judge = Runnable {
        val f = waiting.removeFirstOrNull() ?: return@Runnable
        if (f.value > f.before && shake.shaken(f.from, f.to)) prefs.put("shaken", "${today()}|${shaken() + (f.value - f.before)}")
        take(f.value)
        if (on) changed()
    }

    /** How many of today's steps were only shaking. */
    private fun shaken(): Int = prefs.text("shaken")?.split('|')?.takeIf { it[0] == today().toString() }?.getOrNull(1)?.toIntOrNull() ?: 0

    private val moving = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!on) return
            val (x, y, z) = event.values
            shake.add(event.timestamp / 1_000_000, sqrt((x * x + y * y + z * z).toDouble()))
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun take(value: Long) {
        val now = System.currentTimeMillis()
        val s = Logic.steps(Logic.StepState.read(prefs.text("steps")), today(), value, boot, now, Blocks.startOfDay(), now - SystemClock.elapsedRealtime())
        prefs.put("steps", s.save())
        day.sensor(s.day, s.today(), now, silent || !Health.allowed(ctx), firstDay(), shaken())
    }

    private var before = -1L
    private val stepping = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!on) return
            val now = SystemClock.elapsedRealtime()
            // Some phones use another clock for their sensors; a time that makes no sense is taken as "now".
            val at = (event.timestamp / 1_000_000).let { if (now - it in 0..60_000) it else now }
            if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) walk.step(at, now) else {
                val total = event.values[0].toLong()
                if (before in 0 until total) walk.step(at, now, (total - before).toInt())
                before = total
            }
            check()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val rest = Runnable { check() }

    private fun check() {
        val now = walk.walking(SystemClock.elapsedRealtime())
        main.removeCallbacks(rest)
        if (now) main.postDelayed(rest, 500)
        if (now == walking) return
        walking = now
        changed()
    }

    companion object {
        private const val SETTLE_MS = 1200L
        private const val JUDGE_MS = 1300L
        /** Switching a sensor on or off takes a slow phone some time. One thread does it, in order, and ends when it has nothing to do. */
        private val sensors = ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue())
        /** The step counter may be this far behind. */
        private const val SPAN_MS = 10_000L
        private const val MOTION_US = 40_000
        private const val MOTION_LATE_US = 1_000_000

        /** Kept while the launcher runs, also when home is built again. */
        private val day = Logic.DayCount()
        /** Health Connect had nothing to say, so the sensor counts alone. */
        private var silent = false

        fun available(ctx: Context): Boolean =
            (ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager).getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

        private fun today(): Int = Calendar.getInstance().let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
    }
}

// ---------------------------------------------------------------- mobile signal

/**
 * Google's search suggestions, asked for only when switched on. It waits for a short pause in the typing,
 * so not every letter is sent, and sends the text with the phone's language, but no account and no cookies.
 * If Google does not answer, there are simply no suggestions; searching still works.
 */
class Suggest(private val done: (String, List<String>) -> Unit) {
    private var latest = ""
    private val ask = Runnable {
        val q = latest
        thread {
            val list = try {
                Logic.suggestions(Weather.get("https://suggestqueries.google.com/complete/search?client=firefox&ie=utf-8&oe=utf-8&hl=" + Locale.getDefault().language + "&q=" + URLEncoder.encode(q, "UTF-8"), 4000))
            } catch (e: Exception) {
                emptyList()
            }
            main.post { if (q == latest) done(q, list) }
        }
    }

    fun type(query: String) {
        latest = query
        main.removeCallbacks(ask)
        if (query.length >= 2) main.postDelayed(ask, 250)
    }

    fun stop() = type("")
}

/** One SIM as the top strip shows it. [label] is the network name, such as LTE, or empty if not known. */
class Sim(val subId: Int, var level: Int = 0, var label: String = "", var roaming: Boolean = false)

/** The sign a phone puts on its network icons when they lead to no internet. */
enum class Mark { NONE, BANG, CROSS }

/**
 * How this phone draws its own network icons. Phone makers use different designs, and Android gives
 * no direct answer, so it is read from the pictures inside Android's own top bar. Worked out once.
 */
class SignalStyle private constructor(
    /** Newer Android draws two SIMs as one icon: bars for the data SIM, dots below for the other. */
    val stacked: Boolean,
    /** The phone's own shape for levels 0 to 4, or null where plain bars are right. */
    val art: List<Array<String>>?,
    /** The same for Wi-Fi, or null where a dot and three arcs are right. */
    val wifi: List<Array<String>>?,
    val mark: Mark,
    /** True if the launcher's strip can look like this phone's own bar. If not, the phone's bar is better left in place. */
    val known: Boolean,
) {
    companion object {
        private var saved: SignalStyle? = null
        private const val ROWS = 9
        private const val SHOT = 144

        /** Makers that keep plain Android's own icons; the rest carry these pictures unused, so they must not be trusted there. */
        private val PLAIN = setOf("google", "motorola", "sony", "fairphone", "hmd global", "nokia")

        /** Also asked for beside the main thread at the start; whoever comes second waits for the first. */
        @Synchronized
        fun of(ctx: Context): SignalStyle = saved ?: kept(ctx).also { saved = it }

        /**
         * Reading it opens the phone's whole top bar app, which then stays in memory (8 MB on a Redmi). So the result is
         * kept, until that app or Android is updated, or for a week, because on some phones a theme changes the icons.
         */
        private fun kept(ctx: Context): SignalStyle {
            val prefs = Prefs(ctx)
            val bar = try {
                ctx.packageManager.getPackageInfo(BAR, 0).lastUpdateTime
            } catch (e: PackageManager.NameNotFoundException) {
                0L
            }
            val week = System.currentTimeMillis() / (7 * 24 * 60 * 60 * 1000L)
            val mark = Integer.toHexString("$VERSION ${Build.FINGERPRINT} $bar $week".hashCode())
            prefs.text("barStyle")?.split(' ')?.takeIf { it.size == 6 && it[0] == mark }?.let { p ->
                val sign = Mark.entries.firstOrNull { it.name == p[4] }
                if (sign != null) return SignalStyle(p[1] == "1", Logic.unpackArt(p[2]), Logic.unpackArt(p[3]), sign, p[5] == "1")
            }
            return read(ctx).also {
                prefs.put("barStyle", listOf(mark, if (it.stacked) "1" else "0", Logic.packArt(it.art), Logic.packArt(it.wifi), it.mark.name, if (it.known) "1" else "0").joinToString(" "))
            }
        }

        /** Raise this when the reading itself changes. */
        private const val VERSION = 1

        private fun read(ctx: Context): SignalStyle {
            val bar = try {
                ctx.packageManager.getResourcesForApplication(BAR)
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
            if (Build.MANUFACTURER.lowercase(Locale.ROOT) !in PLAIN) {
                return SignalStyle(false, bar?.let { b -> shapes(b, BAR) { "stat_sys_signal_$it" } }, null, Mark.NONE, false)
            }
            // The four round bars of Android 16 and later: the launcher's own bars are the same design.
            if (bar != null && id(bar, "ic_mobile_4_4_bar", BAR) != 0) {
                val mark = if (id(bar, "ic_mobile_4_4_bar_error", BAR) != 0) Mark.BANG else Mark.NONE
                return SignalStyle(Build.VERSION.SDK_INT >= 36, null, null, mark, true)
            }
            // Before that: a triangle and a fan. The sign on them is a line drawing whose name tells which one it is.
            val system = Resources.getSystem()
            val art = shapes(system, "android") { "ic_signal_cellular_${it}_4_bar" }
            val mark = when {
                art == null -> Mark.NONE
                id(system, "config_signalAttributionPath", "android", "string") != 0 -> Mark.BANG
                id(system, "config_signalXPath", "android", "string") != 0 -> Mark.CROSS
                else -> Mark.NONE
            }
            return SignalStyle(false, art, art?.let { shapes(system, "android") { "ic_wifi_signal_$it" } }, mark, art != null)
        }

        private const val BAR = "com.android.systemui"

        @SuppressLint("DiscouragedApi")
        private fun id(res: Resources, name: String, pkg: String, kind: String = "drawable") = res.getIdentifier(name, kind, pkg)

        /** Draws the phone's five signal pictures and turns them into pixels. Null if any is missing or unreadable. */
        private fun shapes(res: Resources, pkg: String, name: (Int) -> String): List<Array<String>>? = try {
            val shots = (0..4).map { level ->
                val d = id(res, name(level), pkg).takeIf { it != 0 }?.let { res.getDrawable(it, null) }
                if (d == null || d.intrinsicWidth <= 0) null
                else {
                    val b = Bitmap.createBitmap(SHOT, SHOT, Bitmap.Config.ARGB_8888)
                    val k = SHOT.toFloat() / max(d.intrinsicWidth, d.intrinsicHeight)
                    d.setBounds(0, 0, (d.intrinsicWidth * k).toInt(), (d.intrinsicHeight * k).toInt())
                    d.draw(Canvas(b))
                    IntArray(SHOT * SHOT).also { b.getPixels(it, 0, SHOT, 0, 0, SHOT, SHOT); b.recycle() }
                }
            }
            if (shots.any { it == null }) null else pixels(shots.map { it!! })
        } catch (e: RuntimeException) {
            null
        }

        private fun pixels(shots: List<IntArray>): List<Array<String>>? {
            // The edges of the full icon, without the empty space around it.
            // Plain loops: this runs while the launcher starts.
            var left = SHOT
            var right = 0
            var top = SHOT
            var bottom = 0
            val full = shots[4]
            for (y in 0 until SHOT) for (x in 0 until SHOT) if (full[y * SHOT + x] ushr 24 > 127) {
                if (x < left) left = x
                if (x >= right) right = x + 1
                if (y < top) top = y
                bottom = y + 1
            }
            if (right == 0) return null
            val w = (ROWS * (right - left) / (bottom - top).toFloat()).roundToInt()
            if (w !in 5..16) return null
            val covers = shots.map { px ->
                FloatArray(w * ROWS) { i ->
                    val x0 = left + (i % w) * (right - left) / w
                    val x1 = left + (i % w + 1) * (right - left) / w
                    val y0 = top + (i / w) * (bottom - top) / ROWS
                    val y1 = top + (i / w + 1) * (bottom - top) / ROWS
                    var sum = 0
                    for (y in y0 until y1) for (x in x0 until x1) sum += px[y * SHOT + x] ushr 24
                    sum / 255f / ((x1 - x0) * (y1 - y0)).coerceAtLeast(1)
                }
            }
            return covers.map { Logic.signalArt(covers[4], it, w) }.takeIf { Logic.signalReads(it) }
        }
    }
}

/**
 * Follows the signal of every SIM in the phone. Needs no permission: it only hears bars,
 * network type and which SIM carries data, never numbers or calls.
 */
class SignalWatcher(private val ctx: Context, private val onChange: () -> Unit) {
    private val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val stops = ArrayList<() -> Unit>()
    var sims: List<Sim> = emptyList()
        private set
    /** The SIM that mobile data goes through. */
    var dataSub = SubscriptionManager.INVALID_SUBSCRIPTION_ID
        private set

    /** The switch for mobile data is off. Stays false if the phone does not tell. */
    var dataOff = false
        private set

    @SuppressLint("MissingPermission") // the network permission is enough; a phone that refuses is caught by attempt
    private fun readData() = attempt {
        val sub = SubscriptionManager.getDefaultDataSubscriptionId().takeIf { it >= 0 } ?: dataSub
        val data = if (sub >= 0) tm?.createForSubscriptionId(sub) else tm
        dataOff = data != null && sims.isNotEmpty() && !data.isDataEnabled
    }

    /** Android keeps the switch in its settings, one for each SIM, and tells when one changes. */
    private fun watchData() = attempt {
        val seen = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                readData()
                onChange()
            }
        }
        for (name in listOf("mobile_data") + sims.filter { it.subId >= 0 }.map { "mobile_data" + it.subId }) {
            ctx.contentResolver.registerContentObserver(Settings.Global.getUriFor(name), false, seen)
        }
        stops += { ctx.contentResolver.unregisterContentObserver(seen) }
    }

    fun start() {
        stop()
        val tm = tm
        sims = if (tm == null) emptyList() else find(tm)
        dataSub = if (Build.VERSION.SDK_INT >= 30) SubscriptionManager.getActiveDataSubscriptionId() else SubscriptionManager.getDefaultDataSubscriptionId()
        if (tm != null) {
            for (sim in sims) attempt { watch(if (sims.size == 1 && sim.subId < 0) tm else tm.createForSubscriptionId(sim.subId), sim) }
            if (Build.VERSION.SDK_INT >= 31) attempt { stops += Api31.dataSim(tm, ctx) { dataSub = it; readData(); onChange() } }
        }
        readData()
        watchData()
        onChange()
    }

    fun stop() {
        for (s in stops) attempt(s)
        stops.clear()
    }

    /** Some phones restrict parts of this; whatever they refuse is left out. */
    private fun attempt(f: () -> Unit) {
        try {
            f()
        } catch (e: RuntimeException) {
        }
    }

    @Suppress("DEPRECATION")
    private fun find(tm: TelephonyManager): List<Sim> {
        val sm = ctx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
        if (Build.VERSION.SDK_INT >= 29 && sm != null) {
            val slots = if (Build.VERSION.SDK_INT >= 30) tm.activeModemCount else tm.phoneCount
            return (0 until slots).mapNotNull { slot ->
                val state = tm.getSimState(slot)
                if (state == TelephonyManager.SIM_STATE_ABSENT || state == TelephonyManager.SIM_STATE_UNKNOWN) null
                else sm.getSubscriptionIds(slot)?.firstOrNull { it >= 0 }?.let { Sim(it) }
            }
        }
        return if (tm.simState == TelephonyManager.SIM_STATE_READY) listOf(Sim(SubscriptionManager.INVALID_SUBSCRIPTION_ID)) else emptyList()
    }

    @Suppress("DEPRECATION")
    private fun watch(tm: TelephonyManager, sim: Sim) {
        if (Build.VERSION.SDK_INT >= 31) {
            stops += Api31.sim(tm, ctx, sim, onChange)
            return
        }
        val l = object : PhoneStateListener() {
            @Deprecated("Deprecated in Java")
            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                sim.level = signalStrength.level
                onChange()
            }
        }
        tm.listen(l, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
        stops += { tm.listen(l, PhoneStateListener.LISTEN_NONE) }
    }

    @TargetApi(31)
    private object Api31 {
        fun sim(tm: TelephonyManager, ctx: Context, sim: Sim, onChange: () -> Unit): () -> Unit {
            val cb = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener, TelephonyCallback.DisplayInfoListener {
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                    sim.level = signalStrength.level
                    onChange()
                }

                override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
                    sim.label = Logic.networkLabel(info.networkType, info.overrideNetworkType)
                    sim.roaming = tm.isNetworkRoaming
                    onChange()
                }
            }
            tm.registerTelephonyCallback(ctx.mainExecutor, cb)
            return { tm.unregisterTelephonyCallback(cb) }
        }

        fun dataSim(tm: TelephonyManager, ctx: Context, onSub: (Int) -> Unit): () -> Unit {
            val cb = object : TelephonyCallback(), TelephonyCallback.ActiveDataSubscriptionIdListener {
                override fun onActiveDataSubscriptionIdChanged(subId: Int) = onSub(subId)
            }
            tm.registerTelephonyCallback(ctx.mainExecutor, cb)
            return { tm.unregisterTelephonyCallback(cb) }
        }
    }
}

/**
 * Where the phone is, for the weather. Uses only the "approximate location" permission,
 * asks once per check (no tracking in the background), and the position is rounded to
 * about a kilometre before it is used for anything.
 */
object Where {
    private val main = Handler(Looper.getMainLooper())

    fun allowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun exactAllowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** The person chose the exact place and Android allows it. Otherwise Android moves the place by a few kilometres. */
    fun exact(ctx: Context, prefs: Prefs) = prefs.text("placeExact") == "1" && exactAllowed(ctx)

    /**
     * Calls [done] on the main thread with the position, or null if the phone cannot tell. With [exact] a rough answer
     * is only used when there is no better one; with [now] the same goes for a position from a while ago.
     */
    @SuppressLint("MissingPermission")
    fun find(ctx: Context, exact: Boolean, now: Boolean, done: (Location?) -> Unit) {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (lm == null || !allowed(ctx)) return done(null)
        try {
            val providers = lm.getProviders(true)
            // A position the phone already knows costs no battery at all, so use it if it is recent.
            val last = providers.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
            fun good(l: Location) = !exact || l.hasAccuracy() && l.accuracy <= 500f
            val old = if (!now) 120 else if (exact) 2 else 30 // minutes
            if (last != null && good(last) && System.currentTimeMillis() - last.time < old * 60_000L) return done(last)
            // Otherwise ask each source in turn until one answers: the phone's combined source first,
            // then mobile network and Wi-Fi, then satellites.
            val order = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { it in providers }
            var best: Location? = null
            fun ask(n: Int) {
                val provider = order.getOrNull(n) ?: return done(best ?: last)
                // Satellites use the most battery: not for a better answer that nobody is waiting for.
                if (provider == LocationManager.GPS_PROVIDER && best != null && !now) return done(best)
                try {
                    one(ctx, lm, provider, if (last == null) 20_000 else if (exact) 12_000 else 8_000, exact && now) {
                        if (it != null && good(it)) done(it) else {
                            if (it != null && it.accuracy < (best?.accuracy ?: Float.MAX_VALUE)) best = it
                            ask(n + 1)
                        }
                    }
                } catch (e: RuntimeException) {
                    ask(n + 1)
                }
            }
            ask(0)
        } catch (e: RuntimeException) {
            done(null)
        }
    }

    /** One answer from one source, or null if it has none within its time limit. [best] uses satellites as well: only while someone is waiting for it. */
    @SuppressLint("MissingPermission")
    private fun one(ctx: Context, lm: LocationManager, provider: String, wait: Long, best: Boolean, done: (Location?) -> Unit) {
        if (Build.VERSION.SDK_INT >= 30) {
            val stop = CancellationSignal()
            var over = false
            fun end(l: Location?) {
                if (over) return
                over = true
                main.removeCallbacksAndMessages(stop)
                done(l)
            }
            if (best && Build.VERSION.SDK_INT >= 31) {
                val how = LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).setDurationMillis(wait).build()
                lm.getCurrentLocation(provider, how, stop, ctx.mainExecutor) { end(it) }
            } else lm.getCurrentLocation(provider, stop, ctx.mainExecutor) { end(it) }
            // Android itself waits half a minute, for each source.
            main.postAtTime({
                stop.cancel()
                end(null)
            }, stop, SystemClock.uptimeMillis() + wait)
            return
        }
        var answered = false
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (answered) return
                answered = true
                done(location)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        @Suppress("DEPRECATION")
        lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        main.postDelayed({
            if (!answered) {
                answered = true
                lm.removeUpdates(listener)
                done(null)
            }
        }, wait)
    }

    /**
     * The name of the place at a position, from the phone's own place lookup: the neighbourhood when the position is
     * [exact], otherwise the town, because a neighbourhood would be a guess. Null if it has none.
     */
    fun name(ctx: Context, lat: Double, lon: Double, exact: Boolean, done: (String?) -> Unit) {
        Thread({
            fun look(): String? = try {
                @Suppress("DEPRECATION")
                val a = if (Geocoder.isPresent()) Geocoder(ctx, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull() else null
                Logic.areaName(a?.subLocality, listOf(a?.locality, a?.subAdminArea, a?.adminArea), exact)
            } catch (e: Exception) {
                null
            }
            // The lookup goes over the internet and sometimes fails once.
            val name = look() ?: if (Geocoder.isPresent()) {
                Thread.sleep(1500)
                look()
            } else null
            main.post { done(name) }
        }, "place-name").start()
    }
}
