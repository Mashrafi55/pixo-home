package org.retrolauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * The launcher's only activity. Home is always present; other screens are
 * laid over it and removed again. There is no service and no timer: the clock,
 * battery, Wi-Fi and signal update from Android's own notices, and only while
 * the launcher is on screen.
 */
class HomeActivity : Activity() {
    lateinit var prefs: Prefs
        private set
    lateinit var ui: Ui
        private set
    lateinit var repo: AppRepo
        private set
    var insetBottom = 0
        private set

    private lateinit var root: FrameLayout
    private lateinit var home: HomeScreen
    private lateinit var strip: StatusStrip
    private var screen: Screen? = null
    /** Where "back" goes from the open screen; null means home. */
    private var parent: (() -> Screen)? = null
    private var menu: AppMenu? = null
    private var insetTop = 0
    private var insetLeft = 0
    private var insetRight = 0
    /** True when the camera cut-out sits in a top corner, where the strip would otherwise be. */
    private var cornerCutout = false
    /** Left and right edge of a camera hole in the middle of the top edge. */
    private var hole: IntRange? = null
    private var watching = false
    private var pullX = 0f
    private var pullY = 0f
    private var canPull = false
    private var homeDirty = false
    private var wifiLevel = -1
    private var onMobileData = false
    private var onVpn = false
    private val appsListener: () -> Unit = { onApps() }
    private val iconListener: () -> Unit = {
        if (screen == null) home.onApps() else homeDirty = true
        screen?.onIcons()
    }
    private val dateFormat = SimpleDateFormat("EEE d MMM", Locale.getDefault())

    private val ticker = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Android repeats old notices when listening starts, but home has just looked for itself. Only the hotspot is told no other way.
            if (isInitialStickyBroadcast && intent.action != HOTSPOT_CHANGED) return
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> showBattery(intent)
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> showNetwork()
                SIM_CHANGED -> signalWatcher.start() // a SIM was put in, taken out or switched on or off
                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED,
                AudioManager.RINGER_MODE_CHANGED_ACTION,
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED,
                AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED,
                ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED -> showModes()
                HOTSPOT_CHANGED -> strip.set(strip.hotspot, intent.getIntExtra("wifi_state", 0) == HOTSPOT_ON)
                else -> tick()
            }
        }
    }

    /** Android tells us when the network changes, including Wi-Fi strength; nothing is polled. */
    private val networkWatcher = object : ConnectivityManager.NetworkCallback() {
        private var inUse: Network? = null

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            runOnUiThread {
                onVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                onMobileData = !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                onCable = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                if (network != inUse) fresh()
                inUse = network
                mobileWorks = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                showNetwork()
            }
        }

        override fun onLost(network: Network) = runOnUiThread {
            inUse = null
            onMobileData = false
            onCable = false
            mobileWorks = true
            onVpn = false
            showNetwork()
        }
    }

    /**
     * Wi-Fi by itself: when it has no internet, Android moves on to mobile data, but its icon must stay.
     * Whether the internet works is Android's own finding; the launcher checks nothing itself.
     */
    private val wifiWatcher = object : ConnectivityManager.NetworkCallback() {
        private var current: Network? = null

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val strength = if (Build.VERSION.SDK_INT >= 29) caps.signalStrength else Int.MIN_VALUE // the same as "unspecified"
            val known = strength != Int.MIN_VALUE
            val steps = SignalStyle.of(this@HomeActivity).wifi != null
            val level = when {
                !known -> if (steps) 4 else 3
                steps -> Logic.wifiLevel5(strength)
                else -> Logic.wifiLevel(strength)
            }
            runOnUiThread {
                if (network != current) fresh()
                current = network
                wifiLevel = level
                wifiWorks = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                showNetwork()
            }
        }

        override fun onLost(network: Network) = runOnUiThread {
            if (network == current) {
                current = null
                wifiLevel = -1
                wifiWorks = true
                showNetwork()
            }
        }
    }

    private var wifiWorks = true
    private var mobileWorks = true
    private var onCable = false
    private var watchSince = 0L
    private var newUntil = 0L
    private val settled = Runnable { showNetwork() }

    /** Android needs a moment to test a connection made just now, so the sign for "no internet" waits for that. */
    private fun fresh() {
        val now = SystemClock.uptimeMillis()
        if (now - watchSince < 1000) return // not new: this is what was already there when the launcher came back
        newUntil = now + 3000
        root.removeCallbacks(settled)
        root.postDelayed(settled, 3050)
    }

    private val signalWatcher by lazy {
        SignalWatcher(applicationContext) { showNetwork() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        // What a start waits for is read side by side: the apps, the fonts and the look of the phone's own bar.
        repo = AppRepo.get(this)
        if (!repo.loaded) {
            repo.load()
            val app = applicationContext
            thread(name = "bar") { SignalStyle.of(app) }
            Ui.warm(this, prefs)
        }
        ui = Ui(this, prefs)
        styleWindow()

        root = FrameLayout(this)
        home = HomeScreen(this)
        strip = StatusStrip(this, ui)
        root.addView(home, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        root.addView(strip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, stripHeight, Gravity.TOP))
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, wi ->
            readInsets(wi)
            pad(home)
            screen?.let { pad(it) }
            menu?.fit()
            placeStrip()
            showBar() // now that the height of Android's bar is known
            wi
        }
        placeStrip()
        watchBack()

        repo.listeners.add(appsListener)
        repo.iconListeners.add(iconListener)
        if (repo.loaded) onApps()
        if (reopenSetup) {
            reopenSetup = false
            open(SetupScreen(this))
        }
    }

    override fun onDestroy() {
        repo.listeners.remove(appsListener)
        repo.iconListeners.remove(iconListener)
        super.onDestroy()
    }

    /** Between onStart and onStop: the launcher can be seen. */
    private var started = false

    override fun onStart() {
        super.onStart()
        glanced = !sentAway && SystemClock.elapsedRealtime() - stoppedAt < GLANCE_MS
        sentAway = false
        started = true
        Updated.onTop(this, true)
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(SIM_CHANGED)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED)
            addAction(HOTSPOT_CHANGED)
        }
        // The battery broadcast is "sticky": registering returns the current level at once.
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ticker, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(ticker, f)
        // Several of these are sticky, so the battery is asked for by name.
        registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { showBattery(it) }
        showModes()
        (getSystemService(AUDIO_SERVICE) as AudioManager).registerAudioDeviceCallback(soundWatcher, null)
        showSound()
        tick()
        home.refresh(false)
        // Counts may have changed while the launcher was out of sight.
        showBar()
        NotifyService.onChange = {
            showBar()
            home.onNotifications()
            screen?.onNotifications()
        }
        home.shown(true)
        Choreographer.getInstance().removeFrameCallback(nextFrame)
        Choreographer.getInstance().postFrameCallback(nextFrame)
        screen?.onShown()
        if (screen == null) root.post { PhoneWall.sync(this) }
        if (repo.loaded) home.onApps()
        wifiLevel = -1
        newUntil = 0
        wifiWorks = true
        mobileWorks = true
        onCable = false
        onMobileData = false
        onVpn = false
    }

    private val nextFrame = Choreographer.FrameCallback { root.post(listen) }

    /** Steps, signal and network: asking for them takes a slow phone a while, so home is drawn first. */
    private val listen = Runnable {
        if (!started || watching) return@Runnable
        home.listen()
        signalWatcher.start()
        watchSince = SystemClock.uptimeMillis()
        try {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).let {
                it.registerDefaultNetworkCallback(networkWatcher)
                it.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), wifiWatcher)
            }
            watching = true
        } catch (e: RuntimeException) {
            watching = false
        }
    }

    override fun onStop() {
        started = false
        stoppedAt = SystemClock.elapsedRealtime()
        // Locking the phone also stops home, but it is still what comes back after unlocking.
        if ((getSystemService(POWER_SERVICE) as PowerManager).isInteractive) Updated.onTop(this, false)
        unregisterReceiver(ticker)
        (getSystemService(AUDIO_SERVICE) as AudioManager).unregisterAudioDeviceCallback(soundWatcher)
        NotifyService.onChange = null
        Choreographer.getInstance().removeFrameCallback(nextFrame)
        root.removeCallbacks(listen)
        home.shown(false)
        signalWatcher.stop()
        if (watching) {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).let {
                it.unregisterNetworkCallback(networkWatcher)
                it.unregisterNetworkCallback(wifiWatcher)
            }
            watching = false
        }
        super.onStop()
    }

    /** The home button was pressed while the launcher was already open: go back to home. */
    private var stoppedAt = 0L
    /** Between start and resume: a new intent now means coming back, not Home pressed on a visible home. */
    private var glanced = false
    private var sentAway = false

    // Every page or app that Pixo itself opens goes through here; pressing Home there does mean home.
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        sentAway = true
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        PhoneWall.sync(this) // it may have just become the default while it was already open
        // Closing the recent apps looks the same as pressing Home. Setup and its pages stay open when the
        // person was gone only a moment; pressing Home while they can be seen closes them as always.
        val quick = screen is AllAppsScreen || screen is SearchScreen || screen is PausedScreen
        if (screen != null && !quick && glanced) return
        if (started && screen == null && menu == null) home.toTop()
        closeMenu()
        parent = null
        closeScreen()
    }

    // Only Android 12 and older call this; newer versions use the callback in watchBack().
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        back()
    }

    private fun back() {
        if (menu != null) closeMenu() else closeScreen()
    }

    private fun onApps() {
        if (prefs.favourites == null && repo.loaded) prefs.favourites = AppRepo.defaultFavourites(repo.apps)
        home.onApps()
        screen?.onApps()
    }

    /** Once a minute: the clock, and the date or time in the strip. */
    private fun tick() {
        home.tick()
        showStripText()
    }

    private fun showStripText() {
        val now = Date()
        // Home has the big clock, so the strip shows the date there; other screens get the time.
        if (screen == null) strip.setText(dateFormat.format(now), if (prefs.focusOn) getString(R.string.focus) else "")
        else strip.setText(SimpleDateFormat(if (prefs.clock24) "H:mm" else "h:mm a", Locale.getDefault()).format(now), "")
    }

    // ---- screens

    /** Shows [next] over home. [parent] says which screen "back" returns to; without it, back goes home. */
    fun open(next: Screen, parent: (() -> Screen)? = null) {
        closeMenu()
        hideKeyboard()
        screen?.let { root.removeView(it) }
        screen = next
        this.parent = parent
        pad(next)
        root.addView(next, if (covering) menu?.let { root.indexOfChild(it) } ?: -1 else root.indexOfChild(strip), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Home is hidden while a full screen covers it: its animations stop and it is not drawn underneath.
        if (home.visibility == View.VISIBLE && smooth && prefs.moves(Moves.SCREENS) && motionAllowed(this)) {
            // Only a slide: fading would need a second copy of the whole screen in memory.
            next.translationY = ui.px(60f).toFloat()
            // Building the list is the heavy part; the slide starts one frame after it, so it never stutters.
            next.postOnAnimation {
                next.postOnAnimation {
                    next.animate().translationY(0f).setDuration(160).setInterpolator(DecelerateInterpolator(2f)).withEndAction {
                        if (screen === next) home.visibility = View.INVISIBLE
                    }
                }
            }
        } else home.visibility = View.INVISIBLE
        showStripText()
        val edit = (next as? SearchScreen)?.edit ?: (next as? PlaceScreen)?.edit ?: (next as? PausedScreen)?.edit
        if (edit != null) {
            edit.requestFocus()
            edit.post { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(edit, 0) }
        }
    }

    fun closeScreen() {
        val s = screen ?: return
        val up = parent
        if (up != null) {
            open(up()) // open() clears the parent, so the next back goes home
            return
        }
        hideKeyboard()
        root.removeView(s)
        screen = null
        if (homeDirty) rebuildHome()
        home.visibility = View.VISIBLE
        showStripText()
        PhoneWall.sync(this) // a new colour or picture may have been picked
    }

    private fun hideKeyboard() =
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0)

    fun menu(e: AppEntry, paused: Boolean = false) {
        closeMenu()
        menu = AppMenu(this, e, screen == null, paused).also { root.addView(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
    }

    /** Pick how an app's icon is drawn. Back returns to where the app was held. */
    fun iconStyle(e: AppEntry) {
        open(IconStyleScreen(this, e), (screen as? AllAppsScreen)?.place())
    }

    /** This touch is moving something on home, so it must not open Android's panel. */
    fun keepTouch() {
        canPull = false
    }

    fun closeMenu() {
        menu?.let { root.removeView(it) }
        menu = null
    }

    /**
     * Always answers the back gesture. On home there is nothing to go back to, so it does nothing there;
     * left to Android, home would be closed and opened again, with its animation.
     */
    private fun watchBack() {
        if (Build.VERSION.SDK_INT < 33) return
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
    }

    /** The blocks or the apps on home were edited: rebuild home when the edit screen closes. */
    fun homeChanged() {
        homeDirty = true
    }

    fun rebuildHome(scrolled: Int = 0) {
        homeDirty = false
        home.shown(false)
        root.removeView(home)
        home = HomeScreen(this)
        pad(home)
        root.addView(home, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        home.onApps()
        home.refresh(true)
        // Out of sight it stays quiet; onStart wakes it.
        if (started) {
            home.shown(true)
            home.listen()
        }
        home.scrollTo(scrolled)
    }

    // ---- actions

    /** Opens an app. A paused one shows a small panel to unpause it, and one that Focus holds back its pause screen. */
    fun launch(e: AppEntry) {
        val focus = Logic.paused(prefs.focusOn, prefs.focusApps, e.key, freeUntil[e.key], SystemClock.elapsedRealtime())
        when (Logic.heldBy(prefs.pausedApps, e.key, focus)) {
            "app" -> {
                hideKeyboard()
                menu(e, paused = true)
            }
            "focus" -> open(PausedScreen(this, e), (screen as? AllAppsScreen)?.place())
            else -> openNow(e)
        }
    }

    /** Phone and messages always open, and a website's icon has no pause of its own. */
    fun canPause(e: AppEntry): Boolean = e.shortcut == null && e.component.packageName !in repo.essential

    fun setPaused(e: AppEntry, on: Boolean) {
        prefs.pausedApps = if (on) (prefs.pausedApps + e.key).distinct() else prefs.pausedApps - e.key
        NotifyService.pausesChanged()
        home.onApps()
        screen?.onIcons()
    }

    /** Got past the pause screen: open the app, and leave it free for a few minutes. */
    fun openAnyway(e: AppEntry) {
        freeUntil[e.key] = SystemClock.elapsedRealtime() + Logic.BREAK_MS
        parent = null
        closeScreen()
        openNow(e)
    }

    /** Paused apps, by hand or by Focus, are drawn faint. */
    fun fade(e: AppEntry): Float = if (e.key in prefs.pausedApps || (prefs.focusOn && e.key in prefs.focusApps)) .35f else 1f

    fun setFocus(on: Boolean) {
        prefs.focusOn = on
        freeUntil.clear() // switching it on again starts fresh
        showStripText()
        if (screen == null) home.onFocus() else homeChanged()
    }

    private fun openNow(e: AppEntry) {
        try {
            repo.launch(e)
            e.app?.let { NotifyService.markSeen(it) } // opening the app counts as having looked
        } catch (ex: RuntimeException) {
            Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show()
        }
    }

    fun info(e: AppEntry) {
        try {
            repo.info(e)
        } catch (ex: RuntimeException) {
            Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show()
        }
    }

    /** Apps that came with the phone cannot be removed, so the menu does not offer it. */
    fun canUninstall(e: AppEntry): Boolean = try {
        packageManager.getApplicationInfo(e.component.packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM == 0
    } catch (ex: PackageManager.NameNotFoundException) {
        false
    }

    fun removeShortcut(e: AppEntry) {
        if (!repo.removeShortcut(e)) Toast.makeText(this, R.string.shortcut_failed, Toast.LENGTH_SHORT).show()
    }

    /** Opens Android's own question; nothing is removed without a yes there. */
    fun uninstall(e: AppEntry) = start(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", e.component.packageName, null)).putExtra(Intent.EXTRA_USER, e.user))

    /** Android's settings start over, or an old page that is still open there would show instead of the one asked for. */
    private fun fresh(intent: Intent): Intent {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.action?.startsWith("android.settings.") == true) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return intent
    }

    fun start(intent: Intent) {
        try {
            startActivity(fresh(intent))
        } catch (ex: RuntimeException) {
            Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show()
        }
    }

    /** Opens the first of [intents] that the phone can show. Says nothing if none can; returns whether one opened. */
    fun startFirst(intents: List<Intent>): Boolean {
        for (i in intents) {
            try {
                startActivity(fresh(i))
                return true
            } catch (ex: RuntimeException) {
                // Not on this phone; try the next one.
            }
        }
        return false
    }

    /** Whether home has all the apps it can show; says so if it does. */
    fun homeFull(): Boolean {
        val full = prefs.favourites.orEmpty().count { repo.byKey(it) != null } >= HomeScreen.MAX_FAVOURITES
        if (full) Toast.makeText(this, getString(R.string.home_full, HomeScreen.MAX_FAVOURITES), Toast.LENGTH_SHORT).show()
        return full
    }

    fun toggleFavourite(e: AppEntry) {
        val list = prefs.favourites.orEmpty().toMutableList()
        if (!list.remove(e.key)) {
            if (homeFull()) return
            list.add(e.key)
        }
        prefs.favourites = list
        home.onApps()
    }

    /** Asks for one optional permission, after the person tapped the block that needs it. */
    fun ask(vararg permission: String) = requestPermissions(permission, 1)

    /** Asks to read the day's steps from Health Connect. After two refusals Android no longer shows the question. */
    fun askHealth() {
        prefs.put("healthAsked", prefs.number("healthAsked") + 1)
        ask(Health.PERMISSION)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        home.refresh(true)
        screen?.onPermission()
    }

    fun refreshHome() = home.refresh(true)

    /** Colour, font or layout changed: rebuild everything and come back to Setup. */
    fun restyle() {
        reopenSetup = true
        recreate()
    }

    fun isDefaultLauncher(): Boolean = PhoneWall.isDefault(this)

    /** Android's own gallery page: only the one picked photo can be read, without any permission. */
    fun pickPhoto() {
        val i = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES)
        else Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(i.setType("image/*"), PHOTO)
        } catch (ex: RuntimeException) {
            Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val photo = data?.data
        if (requestCode != PHOTO || resultCode != RESULT_OK || photo == null) return
        val m = DisplayMetrics().also { @Suppress("DEPRECATION") windowManager.defaultDisplay.getRealMetrics(it) }
        thread {
            val ok = PhoneWall.keep(applicationContext, photo, m.widthPixels, m.heightPixels)
            runOnUiThread { (screen as? WallScreen)?.picked(ok) }
        }
    }

    /** Another launcher may be chosen on the page that opens now, so look a few times whether that has happened. */
    fun chooseLauncher() {
        start(Intent(Settings.ACTION_HOME_SETTINGS))
        val app = applicationContext
        for (s in listOf(4, 8, 15, 30, 60)) Handler(Looper.getMainLooper()).postDelayed({ thread { PhoneWall.check(app) } }, s * 1000L)
    }

    // ---- status strip and window

    private fun showBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val percent = level * 100 / scale
        strip.battery.level = percent
        strip.battery.contentDescription = getString(R.string.battery_desc, percent)
        strip.percent.text = String.format(Locale.getDefault(), "%d%%", percent)
        strip.set(strip.bolt, i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
    }

    /** Wi-Fi of -1 means not connected. As in Android's own bar, the network name shows only while mobile data is in use. */
    private fun showNetwork() {
        strip.wifi.visibility = if (wifiLevel < 0) View.GONE else View.VISIBLE
        val tested = SystemClock.uptimeMillis() >= newUntil
        strip.wifi.show(wifiLevel.coerceAtLeast(0), tested && !wifiWorks)
        strip.wifi.contentDescription = getString(if (wifiWorks || !tested) R.string.wifi_desc else R.string.wifi_none_desc)
        strip.set(strip.cable, onCable)
        val plane = airplane()
        strip.set(strip.plane, plane)
        strip.set(strip.vpn, onVpn)
        val off = signalWatcher.dataOff
        val trouble = if (!Logic.mobileTrouble(off, onMobileData, mobileWorks || !tested)) null else getString(if (off) R.string.data_off_desc else R.string.data_none_desc)
        strip.showSims(if (plane) emptyList() else signalWatcher.sims, signalWatcher.dataSub, onMobileData, trouble)
    }

    private fun airplane() = Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0

    /** Do not disturb, or else vibrate or silent; battery and data saver; the next alarm. */
    private fun showModes() {
        Beat.check(this)
        val filter = (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).currentInterruptionFilter
        val ringer = (getSystemService(AUDIO_SERVICE) as AudioManager).ringerMode
        val dnd = filter > NotificationManager.INTERRUPTION_FILTER_ALL
        when {
            dnd -> strip.quiet.show(GlyphView.DND, getString(R.string.dnd_desc))
            ringer == AudioManager.RINGER_MODE_VIBRATE -> strip.quiet.show(GlyphView.VIBRATE, getString(R.string.vibrate_desc))
            ringer == AudioManager.RINGER_MODE_SILENT -> strip.quiet.show(GlyphView.SILENT, getString(R.string.silent_desc))
        }
        strip.set(strip.quiet, dnd || ringer != AudioManager.RINGER_MODE_NORMAL)
        strip.set(strip.saver, (getSystemService(POWER_SERVICE) as PowerManager).isPowerSaveMode)
        strip.set(strip.alarm, (getSystemService(ALARM_SERVICE) as AlarmManager).nextAlarmClock != null)
        strip.set(strip.dataSaver, (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
    }

    /** Headphones and speakers. Asking the sound system needs no Bluetooth permission. */
    private val soundWatcher = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = showSound()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = showSound()
    }

    private fun showSound() {
        val types = (getSystemService(AUDIO_SERVICE) as AudioManager).getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        strip.set(strip.bluetooth, types.any { it in BLUETOOTH_SOUND })
        strip.set(strip.headset, types.any { it in WIRED_SOUND })
    }

    /** As high as Android's own bar, so everything sits where people expect it. */
    private val stripHeight: Int get() = maxOf(if (cornerCutout) 0 else barHeight, ui.px(22f * ui.topScale))
    private var barHeight = 0

    /** Top of the strip: near the screen edge, or under a cut-out that sits in a corner. */
    private val stripTop: Int get() = if (cornerCutout) insetTop else 0

    private fun placeStrip() {
        // The strip is wider than the rest of the screen, like Android's own bar, to leave room beside the camera.
        strip.setPadding(insetLeft + ui.side + ui.px(17f), 0, insetRight + ui.side + ui.px(12f), 0)
        strip.hole = if (cornerCutout) null else hole
        (strip.layoutParams as FrameLayout.LayoutParams).let {
            val top = if (covering) 0 else stripTop
            if (it.topMargin != top || it.height != stripHeight) {
                it.topMargin = top
                it.height = stripHeight
                strip.layoutParams = it
                if (covering) LockService.resize(coverBox, stripHeight)
            }
        }
    }

    private fun pad(v: View) {
        val h = ui.side + ui.px(28f)
        v.setPadding(insetLeft + h, stripTop + stripHeight + ui.px(3f), insetRight + h, insetBottom + ui.px(12f))
    }

    @Suppress("DEPRECATION")
    private fun readInsets(wi: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val i = wi.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            insetLeft = i.left
            insetTop = i.top
            insetRight = i.right
            insetBottom = i.bottom
        } else {
            insetLeft = wi.systemWindowInsetLeft
            insetTop = wi.systemWindowInsetTop
            insetRight = wi.systemWindowInsetRight
            insetBottom = wi.systemWindowInsetBottom
        }
        barHeight = if (Build.VERSION.SDK_INT >= 30) wi.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top else {
            val id = resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id != 0) resources.getDimensionPixelSize(id) else 0
        }
        cornerCutout = false
        hole = null
        if (Build.VERSION.SDK_INT >= 28) {
            val w = root.width.takeIf { it > 0 } ?: ui.widthPx
            for (r in wi.displayCutout?.boundingRects.orEmpty()) {
                if (r.top <= 0 && r.width() in 1 until w && r.bottom > ui.px(12f)) hole = r.left..r.right
                if (r.top <= 0 && r.width() > 0 && (r.left < w * .3f || r.right > w * .7f)) cornerCutout = true
            }
        }
    }

    /** Draws edge to edge and hides Android's own status bar, which a launcher cannot restyle. */
    @Suppress("DEPRECATION")
    private fun styleWindow() {
        // Asked for first: creating it reads the theme, which would undo the settings below.
        val decor = window.decorView
        window.setBackgroundDrawable(null) // home or a screen always covers it; painting it too would be wasted work
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        // Without this, phones up to Android 14 leave a black strip beside the notch while their own bar is hidden.
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        // Dark icons in Android's bars on a light colour, light ones on a dark colour.
        val darkIcons = if (ui.pal.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            decor.windowInsetsController?.setSystemBarsAppearance(if (ui.pal.dark) 0 else light, light)
            // Some phones with Android 11 only look at the old way of saying it.
            decor.systemUiVisibility = darkIcons
        } else {
            decor.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or darkIcons
        }
        showBar()
    }

    /**
     * Android's own status bar is hidden and the launcher's strip takes its place, except while a chat
     * bubble is open: Android pushes bubbles off the screen whenever its bar is hidden, so then its bar
     * stays. With the accessibility access that double tap uses, the strip then lies over Android's bar;
     * without it, Android's bar shows instead of the strip. One swipe down opens Android's panel: see dispatchTouchEvent.
     */
    @Suppress("DEPRECATION")
    private fun showBar() {
        val phones = phonesBar || NotifyService.bubbles
        if (::strip.isInitialized) {
            strip.showNotes(NotifyService.icons)
            // Without the height it would lie over only a part of Android's bar, and both would show.
            cover(barHeight > 0 && !phonesBar && phones && inFront && hasWindowFocus() && !cornerCutout && LockService.active)
            strip.visibility = if (phones && !covering) View.INVISIBLE else View.VISIBLE
        }
        val decor = window.decorView
        if (Build.VERSION.SDK_INT >= 30) {
            val c = decor.windowInsetsController ?: return
            c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (phones) c.show(WindowInsets.Type.statusBars()) else c.hide(WindowInsets.Type.statusBars())
        } else {
            val hidden = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            decor.systemUiVisibility = if (phones) decor.systemUiVisibility and hidden.inv() else decor.systemUiVisibility or hidden
        }
    }

    /** The phone's own bar stays all the time: chosen in Setup, or because its look could not be copied. */
    val phonesBar: Boolean by lazy { Logic.phonesBar(prefs.topBar, SignalStyle.of(this).known) }
    private var inFront = false
    /** Phones with very little memory open screens at once, without the short slide. */
    private val smooth by lazy { !(getSystemService(ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice }
    private var covering = false
    private val coverBox by lazy {
        object : FrameLayout(this) {
            private var fromY = 0f

            override fun dispatchDraw(canvas: Canvas) {
                // The same background as the screen below, so no edge shows.
                (screen ?: home).background?.draw(canvas)
                super.dispatchDraw(canvas)
            }

            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) fromY = ev.rawY
                if (ev.actionMasked == MotionEvent.ACTION_MOVE && covering && ev.rawY - fromY > ui.px(10f)) openPanel()
                return true
            }
        }
    }

    /** Moves the strip onto Android's bar, or back into the launcher. */
    private fun cover(on: Boolean) {
        if (on == covering) return
        if (on) {
            if (!LockService.active) return
            root.removeView(strip)
            coverBox.addView(strip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, stripHeight, Gravity.TOP))
            covering = LockService.cover(coverBox, stripHeight)
            if (covering) return
        } else {
            covering = false
            LockService.uncover(coverBox)
            if (NotifyService.bubbles) strip.visibility = View.INVISIBLE // Android's bar shows now, never both
        }
        coverBox.removeView(strip)
        val at = menu?.let { root.indexOfChild(it) } ?: -1
        root.addView(strip, at, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, stripHeight, Gravity.TOP).apply { topMargin = stripTop })
    }

    override fun onResume() {
        super.onResume()
        glanced = false
        repo.checkShortcuts()
        inFront = true
        Beat.check(this)
        LockService.onSwitch = { showBar() }
        showBar()
    }

    override fun onPause() {
        inFront = false
        LockService.onSwitch = null
        showBar()
        super.onPause()
    }

    /**
     * One swipe down opens Android's panel with Wi-Fi, data and notifications: from anywhere on home,
     * or from the top edge on other screens. Without this the first swipe would only bring back the
     * hidden status bar, and a second one would be needed.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pullX = ev.x
                pullY = ev.y
                canPull = ev.y < stripTop + stripHeight || (screen == null && menu == null && home.atTop)
            }
            MotionEvent.ACTION_POINTER_DOWN -> canPull = false
            MotionEvent.ACTION_MOVE -> {
                val down = ev.y - pullY
                if (canPull && down > ui.px(40f) && down > abs(ev.x - pullX)) {
                    canPull = false
                    if (openPanel()) {
                        // Whatever was under the finger must not also react.
                        val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                        return true
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    /** Android has no public call for this. If a phone refuses, its own two-swipe way still works. */
    @SuppressLint("WrongConstant", "PrivateApi")
    private fun openPanel(): Boolean = try {
        cover(false)
        root.postDelayed({ showBar() }, 1200) // in case the panel did not come
        Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar"))
        true
    } catch (e: Exception) {
        false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Also after a chat bubble or a pop-up closes, which never hides home. A moment later, so Android has noted it.
        if (hasFocus) root.postDelayed({ if (inFront) NotifyService.checkOpened(this) }, 400)
        showBar()
    }

    private companion object {
        var reopenSetup = false
        /** Away for less than this counts as a look at the recent apps. */
        const val PHOTO = 7
        const val GLANCE_MS = 15_000L
        const val HOTSPOT_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        const val HOTSPOT_ON = 13 // Android's own number for "hotspot is on"
        val BLUETOOTH_SOUND = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID, 26, 27) // 26 and 27: Bluetooth LE
        val WIRED_SOUND = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET)
        const val SIM_CHANGED = "android.intent.action.SIM_STATE_CHANGED"
        /** When each app's free minutes end. In memory only. */
        val freeUntil = HashMap<String, Long>()
    }
}
