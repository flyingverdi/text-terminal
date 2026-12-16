package dev.textterminal.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.app.NotificationManager
import kotlin.math.roundToInt
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.provider.AlarmClock
import android.provider.Settings
import dev.textterminal.core.AlarmSpec
import dev.textterminal.core.AlarmTarget
import dev.textterminal.core.AppEntry
import dev.textterminal.core.IrInfo
import dev.textterminal.core.IrRemotes
import dev.textterminal.core.IrSignal
import android.hardware.ConsumerIrManager
import java.util.concurrent.Executors
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import dev.textterminal.core.GameLaunch
import dev.textterminal.core.LauncherActions
import dev.textterminal.core.TermuxGame
import dev.textterminal.core.NetTab
import dev.textterminal.core.Outcome
import dev.textterminal.core.RingerMode
import dev.textterminal.core.SensorSection
import dev.textterminal.core.SignalSection
import dev.textterminal.core.RadarView
import dev.textterminal.core.SkySection
import dev.textterminal.core.AtcTab
import dev.textterminal.core.StatusIcons
import dev.textterminal.core.SysSection
import dev.textterminal.core.Stopwatch
import dev.textterminal.core.WallpaperStyle

/** Where the launcher gets its app list from, and how it acts on apps. Swapped for a fake in tests. */
interface AppSource : LauncherActions {
    fun load(): List<AppEntry>

    /** Calls [onChange] when apps are installed, removed or updated. Returns an unsubscribe function. */
    fun watch(onChange: () -> Unit): () -> Unit

    /** The saved stopwatch, so it survives the launcher being restarted. */
    fun loadStopwatch(): Stopwatch = Stopwatch()
    fun saveStopwatch(stopwatch: Stopwatch) {}

    /** The user's IR remotes, saved between restarts. */
    fun loadIrRemotes(): IrRemotes = IrRemotes()
    fun saveIrRemotes(remotes: IrRemotes) {}

    /** True once after the app crashed, so the home screen can say so. */
    fun takeCrashNotice(): Boolean = false
}

/**
 * Reads apps through [LauncherApps], the system API meant for home screens.
 * Change events are pushed by the system, so nothing polls in the background.
 */
class LauncherAppsSource(private val context: Context) : AppSource {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val user: UserHandle = Process.myUserHandle()
    private val ownPackage = context.packageName

    /**
     * Every app with a launcher icon. The launcher's own side apps (Signal
     * Viewer, Sensor Viewer, IR Remote, Audio Scope) are listed too; the launcher itself is not, and its
     * side apps can't be `rm`ed, since that would uninstall the launcher.
     */
    override fun load(): List<AppEntry> =
        launcherApps.getActivityList(null, user)
            .filter { it.componentName != ComponentName(ownPackage, MainActivity::class.java.name) }
            .map {
                val own = it.componentName.packageName == ownPackage
                AppEntry(
                    label = it.label.toString(),
                    packageName = it.componentName.packageName,
                    activityName = it.componentName.className,
                    removable = !own && it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0,
                )
            }

    override fun launch(app: AppEntry) {
        launcherApps.startMainActivity(ComponentName(app.packageName, app.activityName), user, null, null)
    }

    /** Opens Android's own uninstall confirmation. Needs REQUEST_DELETE_PACKAGES. */
    override fun uninstall(app: AppEntry) {
        start(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.packageName, null)))
    }

    override fun showInfo(app: AppEntry) {
        start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null)))
    }

    override fun openSettings() {
        start(Intent(Settings.ACTION_SETTINGS))
    }

    /**
     * market:// opens whichever store is installed (Play Store, or F-Droid,
     * Aurora and others that handle it). With no store, Play's website opens
     * in the browser instead.
     */
    override fun findInStore(query: String?): Boolean {
        if (query == null) {
            return tryStart(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MARKET)) ||
                tryStart(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps")))
        }
        fun search(base: String) = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(base).buildUpon().appendQueryParameter("q", query).appendQueryParameter("c", "apps").build(),
        )
        return tryStart(search("market://search")) || tryStart(search("https://play.google.com/store/search"))
    }

    override fun openSignal(section: SignalSection?): Boolean =
        tryStart(SignalActivity.intent(context, section))

    override fun openNfc(): Boolean = tryStart(NfcActivity.intent(context))
    override fun openSysMon(section: SysSection?): Boolean =
        tryStart(SysMonActivity.intent(context, section))

    override fun openAudioScope(): Boolean = tryStart(AudioScopeActivity.intent(context))

    override fun openSensors(section: SensorSection?): Boolean =
        tryStart(SensorActivity.intent(context, section))

    override fun openBle(trackersOnly: Boolean): Boolean =
        tryStart(BleActivity.intent(context, trackersOnly))

    override fun openNetTools(tab: NetTab?, host: String?): Boolean =
        tryStart(NetActivity.intent(context, tab, host))

    override fun openSky(section: SkySection?): Boolean =
        tryStart(SkyActivity.intent(context, section))

    override fun openAtc(airport: String?, tab: AtcTab?): Boolean =
        tryStart(AtcActivity.intent(context, airport, tab))
    override fun openRadar(view: RadarView?, rangeNm: Int?): Boolean =
        tryStart(RadarActivity.intent(context, view, rangeNm))

    override fun playGame(game: TermuxGame): GameLaunch = Termux.play(context, game)

    // --- Phone controls -------------------------------------------------

    private val camera = context.getSystemService(CameraManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** The back camera that has a flash, if any. */
    private val torchCameraId: String? by lazy {
        camera.cameraIdList.firstOrNull { id ->
            camera.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }

    // Android tells us when the torch changes, including from quick settings,
    // so "flashlight" with no argument toggles from the real state.
    @Volatile private var torchOn = false
    private val torchCallback by lazy {
        object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                if (cameraId == torchCameraId) torchOn = enabled
            }
        }.also { camera.registerTorchCallback(it, null) }
    }

    override fun setFlashlight(on: Boolean?): Boolean? {
        val id = torchCameraId ?: return null
        torchCallback
        val target = on ?: !torchOn
        return try {
            camera.setTorchMode(id, target)
            torchOn = target
            target
        } catch (e: android.hardware.camera2.CameraAccessException) {
            // The camera is in use by another app.
            null
        }
    }

    override fun volumePercent(): Int {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        return (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max).roundToInt()
    }

    override fun setVolumePercent(percent: Int) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (percent * max / 100f).roundToInt(), AudioManager.FLAG_SHOW_UI)
    }

    override fun brightnessPercent(): Int {
        val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        return (raw * 100f / 255).roundToInt()
    }

    /** Needs the one-time "Modify system settings" grant (WRITE_SETTINGS). */
    override fun setBrightnessPercent(percent: Int): Outcome {
        if (!Settings.System.canWrite(context)) {
            start(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            return Outcome.NEEDS_PERMISSION
        }
        val resolver = context.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, (percent * 255 / 100f).roundToInt().coerceIn(1, 255))
        return Outcome.DONE
    }

    /** Silent mode, and leaving it, need Do Not Disturb access. */
    override fun setRinger(mode: RingerMode): Outcome {
        val android = when (mode) {
            RingerMode.NORMAL -> AudioManager.RINGER_MODE_NORMAL
            RingerMode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
            RingerMode.SILENT -> AudioManager.RINGER_MODE_SILENT
        }
        return try {
            audio.ringerMode = android
            Outcome.DONE
        } catch (e: SecurityException) {
            if (!notifications.isNotificationPolicyAccessGranted) {
                start(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
            Outcome.NEEDS_PERMISSION
        }
    }

    // --- Jelly Star rear LEDs ("LED belt") --------------------------------
    // Unihertz keeps the LED state in Settings.System keys that any app can
    // read but only their system apps can change, so `leds` shows the state
    // and `leds settings` opens their LED settings screen.

    private val ledKeys = listOf(
        "always on" to "led_belt_always_on_enabled",
        "brightness" to "led_belt_brightness",
        "charging" to "led_belt_charging_enabled",
        "effects" to "led_belt_effect_enabled",
        "music" to "led_belt_effect_music_enabled",
    )

    override fun ledStatus(): List<Pair<String, String>>? {
        val resolver = context.contentResolver
        val values = ledKeys.map { (name, key) -> name to Settings.System.getString(resolver, key) }
        if (values.all { it.second == null }) return null
        return values.map { (name, v) ->
            name to when {
                v == null -> "?"
                name == "brightness" -> v
                v == "1" -> "on"
                v == "0" -> "off"
                else -> v
            }
        }
    }

    override fun openLedSettings(): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).setComponent(ComponentName(LED_SETTINGS_PACKAGE, LED_SETTINGS_ACTIVITY))
        return try {
            start(intent)
            true
        } catch (e: android.content.ActivityNotFoundException) {
            false
        }
    }

    // --- Stopwatch -----------------------------------------------------------
    // Saved as plain numbers on elapsedRealtime, which keeps counting while the
    // phone sleeps and resets only on reboot.

    private val prefs = context.getSharedPreferences("stopwatch", Context.MODE_PRIVATE)

    override fun loadStopwatch(): Stopwatch {
        if (prefs.getLong("boot", -1) != bootId()) return Stopwatch()
        return Stopwatch(
            runningSince = prefs.getLong("runningSince", -1).takeIf { it >= 0 },
            bankedMs = prefs.getLong("bankedMs", 0),
            laps = prefs.getString("laps", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() },
        )
    }

    override fun saveStopwatch(stopwatch: Stopwatch) {
        prefs.edit()
            .putLong("boot", bootId())
            .putLong("runningSince", stopwatch.runningSince ?: -1)
            .putLong("bankedMs", stopwatch.bankedMs)
            .putString("laps", stopwatch.laps.joinToString(","))
            .apply()
    }

    /** Changes on every reboot, when elapsedRealtime starts again from zero. */
    private fun bootId(): Long = (System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()) / 60_000

    // --- Timer --------------------------------------------------------------
    // The Clock app runs the countdown, so it rings even if the launcher is
    // closed and the launcher keeps no timer running itself.

    override fun startTimer(seconds: Int, label: String?): Boolean = tryStart(
        Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .apply { label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } },
    )

    override fun showTimers(): Boolean = tryStart(Intent(AlarmClock.ACTION_SHOW_TIMERS))

    // --- Alarms ---------------------------------------------------------------
    // Android lets other apps add alarms and ask the Clock app to dismiss or
    // snooze them, but not read or edit them. "alarm list" opens Clock for that.

    private val alarmManager = context.getSystemService(android.app.AlarmManager::class.java)

    override fun nextAlarm(): LocalDateTime? = alarmManager.nextAlarmClock?.let {
        LocalDateTime.ofInstant(Instant.ofEpochMilli(it.triggerTime), ZoneId.systemDefault())
    }

    override fun setAlarm(spec: AlarmSpec): Boolean = tryStart(
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, spec.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, spec.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .apply {
                if (spec.days.isNotEmpty()) putExtra(AlarmClock.EXTRA_DAYS, ArrayList(spec.days.map(::calendarDay)))
                spec.label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            },
    )

    override fun showAlarms(): Boolean = tryStart(Intent(AlarmClock.ACTION_SHOW_ALARMS))

    override fun dismissAlarm(target: AlarmTarget): Boolean {
        val intent = Intent(AlarmClock.ACTION_DISMISS_ALARM)
        when (target) {
            AlarmTarget.Next -> intent.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT)
            AlarmTarget.All -> intent.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_ALL)
            is AlarmTarget.At -> intent.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
                .putExtra(AlarmClock.EXTRA_HOUR, target.hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, target.minute)
                .putExtra(AlarmClock.EXTRA_IS_PM, target.hour >= 12)
            is AlarmTarget.Labeled -> intent.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
                .putExtra(AlarmClock.EXTRA_MESSAGE, target.label)
        }
        return tryStart(intent)
    }

    override fun snoozeAlarm(): Boolean = tryStart(Intent(AlarmClock.ACTION_SNOOZE_ALARM))

    /** java.time Monday..Sunday to java.util.Calendar's Sunday=1..Saturday=7, which the Clock app expects. */
    private fun calendarDay(day: DayOfWeek): Int = day.value % 7 + 1

    private fun tryStart(intent: Intent): Boolean = try {
        start(intent)
        true
    } catch (e: android.content.ActivityNotFoundException) {
        false
    }

    private fun start(intent: Intent) {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // --- IR remote -------------------------------------------------------------
    // ConsumerIrManager is Android's API for IR blasters like the Jelly Star's.
    // It only sends; nothing runs until a button is pressed.

    private val ir: ConsumerIrManager? by lazy { context.getSystemService(ConsumerIrManager::class.java) }

    /** One thread, so presses go out in order; transmit() blocks while the code plays. */
    private val irSender by lazy { Executors.newSingleThreadExecutor() }

    override fun irInfo(): IrInfo? {
        val ir = ir ?: return null
        return try {
            if (!ir.hasIrEmitter()) return null
            IrInfo(ir.carrierFrequencies.orEmpty().map { it.minFrequency..it.maxFrequency })
        } catch (e: RuntimeException) {
            null
        }
    }

    /** True while a code is waiting or playing, so a held button or the helicopter stream can't pile up a backlog. */
    private val irBusy = java.util.concurrent.atomic.AtomicBoolean(false)

    override fun transmitIr(signal: IrSignal): Boolean {
        val ir = ir ?: return false
        if (!irBusy.compareAndSet(false, true)) return true
        val pattern = signal.pattern.toIntArray()
        irSender.execute {
            try {
                ir.transmit(signal.frequencyHz, pattern)
            } catch (e: RuntimeException) {
                android.util.Log.w("text-terminal", "IR transmit failed", e)
            } finally {
                irBusy.set(false)
            }
        }
        return true
    }

    private val irPrefs = context.getSharedPreferences("ir", Context.MODE_PRIVATE)

    override fun loadIrRemotes(): IrRemotes = IrRemotes.parse(irPrefs.getString("remotes", "").orEmpty())

    override fun saveIrRemotes(remotes: IrRemotes) {
        irPrefs.edit().putString("remotes", remotes.serialize()).apply()
    }

    // --- status bar icons ---------------------------------------------------------
    // SystemUI hides the slots listed in the secure setting icon_blacklist.
    // Writing it needs WRITE_SECURE_SETTINGS, which only adb can grant. Apps
    // targeting Android 12+ may not be allowed to read it back, so the last
    // value written is also kept here.

    private val iconPrefs = context.getSharedPreferences("icons", Context.MODE_PRIVATE)

    override fun hiddenStatusIcons(): Set<String>? {
        val value = try {
            Settings.Secure.getString(context.contentResolver, ICON_HIDE_LIST)
        } catch (e: SecurityException) {
            return iconPrefs.getString(ICON_HIDE_LIST, null)?.let(StatusIcons::parse)
        }
        return StatusIcons.parse(value)
    }

    override fun setHiddenStatusIcons(slots: Set<String>?): Boolean {
        if (context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val value = StatusIcons.format(slots ?: StatusIcons.DEFAULT_HIDDEN)
        return try {
            Settings.Secure.putString(context.contentResolver, ICON_HIDE_LIST, value)
            iconPrefs.edit().putString(ICON_HIDE_LIST, value).apply()
            true
        } catch (e: SecurityException) {
            false
        }
    }

    override fun ownPackage(): String = context.packageName

    override fun appVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty()

    override fun lastCrash(): String? = CrashLog.last(context)
    override fun clearCrash() = CrashLog.clear(context)

    override fun badgesAllowed(): Boolean = NotificationCounter.isAllowed(context)

    /** Straight to the launcher's own switch if the phone has that screen, else the list of apps. */
    override fun openBadgeSettings(): Boolean =
        tryStart(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NotificationCounter.component(context).flattenToString()),
        ) || tryStart(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    override fun takeCrashNotice(): Boolean = CrashLog.takeUnseen(context)

    private val wallpaper by lazy { WallpaperPainter(context) }

    override fun setWallpaper(style: WallpaperStyle): Boolean = wallpaper.set(style)

    private companion object {
        const val ICON_HIDE_LIST = "icon_blacklist"
        const val LED_SETTINGS_PACKAGE = "com.agui.ledsettings"
        const val LED_SETTINGS_ACTIVITY = "com.agui.ledsettings.LedSettingsActivity"
    }

    override fun watch(onChange: () -> Unit): () -> Unit {
        val callback = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = onChange()
            override fun onPackageAdded(packageName: String, user: UserHandle) = onChange()
            override fun onPackageChanged(packageName: String, user: UserHandle) = onChange()
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = onChange()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = onChange()
        }
        launcherApps.registerCallback(callback)
        return { launcherApps.unregisterCallback(callback) }
    }
}
