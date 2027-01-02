package com.zeshan.securesnap

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Binder
import android.os.PowerManager
import android.app.KeyguardManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service that watches for the user's normal screenshot and captures secure screens.
 *
 * The user's on/off choice is stored, and only the user changes it (app, tile, widget, notification).
 * While it is on, the service waits for Shizuku and resumes by itself whenever Shizuku comes back.
 */
class LogcatWatcher : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watchJob: Job? = null
    private var listening = false
    private var plan:WatchPlan?=null
    private var shotJob:Job?=null
    @Volatile private var epoch=0L
    @Volatile private var owner:IBinder?=null
    @Volatile private var helper:ICaptureService?=null
    private val pm by lazy{getSystemService(PowerManager::class.java)}
    private val keyguard by lazy{getSystemService(KeyguardManager::class.java)}
    private fun desired()=PowerPrefs.read(this).plan(pm.isInteractive,keyguard.isKeyguardLocked,pm.isPowerSaveMode)
    // USER_PRESENT can precede the keyguard's final state, or be omitted by the ROM.
    // Reconcile only while sleeping and interactive. Never wake the device to poll.
    private var wakeCheck: Job? = null
    private fun reconcileWake() {
        wakeCheck?.cancel()
        wakeCheck = null
        if (!pm.isInteractive || !listening || state != State.Sleeping) return
        wakeCheck = scope.launch {
            var attempt = 0
            while (isActive && listening && isEnabled(this@LogcatWatcher) && state == State.Sleeping) {
                delay(when (attempt++) { 0 -> 200L; 1 -> 500L; 2 -> 1000L; else -> 2500L })
                if (!pm.isInteractive) break
                if (desired() != WatchPlan.SLEEP) {
                    refresh()
                    break
                }
            }
        }
    }
    private val powerReceiver=object:BroadcastReceiver(){
        override fun onReceive(c:Context,i:Intent){
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                wakeCheck?.cancel()
                shotJob?.cancel()
            }
            refresh()
        }
    }
    @Volatile private var capturing = false
    @Volatile private var lastRefusedAt = 0L
    @Volatile private var shadeFailure = 0L
    private val colorScreenshotUid by lazy {
        runCatching {
            packageManager.getApplicationInfo("com.oplus.screenshot",0)
                .takeIf { it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0 }?.uid
        }.getOrNull()
    }

    /** Access came, went or was allowed. */
    private val accessChanged: () -> Unit = { scope.launch { refresh() } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every start must reach startForeground, even one that only turns the watcher off.
        startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (intent?.action == ACTION_STOP) setEnabled(this, false)
        // A null intent means the system restarted us after a kill: continue only if the user left it on.
        if (!isEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!listening) {
            ContextCompat.registerReceiver(this,powerReceiver,IntentFilter().apply{
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            },ContextCompat.RECEIVER_NOT_EXPORTED)
            HelperAccess.addListener(accessChanged)
            instance = this
            listening = true
        }
        refresh()
        return START_STICKY
    }

    override fun dump(fd: java.io.FileDescriptor, writer: java.io.PrintWriter, args: Array<out String>) {
        writer.println("watch=$state plan=$plan reader=${watchJob?.isActive==true} interactive=${pm.isInteractive} locked=${keyguard.isKeyguardLocked} retry=${wakeCheck?.isActive==true}")
    }

    override fun onTaskRemoved(rootIntent:Intent?){
        PowerStats.checkpoint(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (listening) { unregisterReceiver(powerReceiver); HelperAccess.removeListener(accessChanged) }
        if (instance === this) instance = null
        suspendReader()
        scope.cancel()
        setState(this, State.Off)
        super.onDestroy()
    }

    private fun suspendReader(){
        epoch++
        watchJob?.cancel()
        shotJob?.cancel()
        watchJob=null;shotJob=null
        val service=helper
        val token=owner
        helper=null;owner=null
        plan=null
        shadeFailure=0;lastRefusedAt=0
        // A blocked pipe read cannot be cancelled by cancelling a coroutine alone.
        if(service!=null && token!=null)cleanup.launch{
            serial.withLock { runCatching{service.stopLogcat(token)} }
        }
    }

    private fun refresh() {
        if (!isEnabled(this)) return
        val next=desired()
        if(next==WatchPlan.SLEEP || SnapClient.status()!=SnapClient.Status.Ready){
            val target=if(next==WatchPlan.SLEEP) State.Sleeping else State.Waiting
            if(watchJob!=null)suspendReader()
            setState(this,target)
            reconcileWake()
            return
        }
        wakeCheck?.cancel()
        wakeCheck=null
        if(plan==next && watchJob?.isActive==true)return
        suspendReader()
        plan=next
        keysOnly=next==WatchPlan.KEYS
        setState(this,State.Waiting)
        startWatching(epoch,keysOnly)
    }

    private fun startWatching(generation:Long,lean:Boolean) {
        watchJob = scope.launch {
            var failures=0
            var retry=false
            while (isActive && generation==epoch && SnapClient.status() == SnapClient.Status.Ready) {
                val token=Binder()
                var connectedAt=0L
                var connection:ICaptureService?=null
                try {
                    if(retry)PowerStats.checkpoint(this@LogcatWatcher,retry=true)
                    val svc = SnapClient.connect(applicationContext)
                    ensureActive()
                    connection=svc
                    owner=token
                    helper=svc
                    val pfd=withContext(Dispatchers.IO){
                        serial.withLock{
                            ensureActive()
                            if(generation!=epoch)throw CancellationException()
                            svc.watchLogcat(TRIGGER,token,lean)
                        }
                    }
                    if(generation!=epoch){pfd.close();return@launch}
                    connectedAt=SystemClock.elapsedRealtime()
                    setState(this@LogcatWatcher, State.Active)
                    Log.i(TAG, "Watching for screenshots")
                    withContext(Dispatchers.IO) {
                        ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().useLines { lines ->
                            for (line in lines) {
                                ensureActive()
                                if(generation!=epoch)break
                                if (line.startsWith("SNAP_REFUSED")) {
                                    // Our own helper logs the same line as shell when its capture fails.
                                    // Generic errors are informational only. Only the signed system
                                    // screenshot package can confirm a failed shade capture.
                                    val uid = line.trim().split(Regex("\\s+")).getOrNull(1)
                                    if (uid != "shell" && uid != "2000") {
                                        lastRefusedAt = SystemClock.elapsedRealtime()
                                        if(uid!=null && parseUid(uid)?.let{it==colorScreenshotUid}==true)
                                            shadeFailure=lastRefusedAt
                                        Diagnostics.log(applicationContext, "phone refused its own screenshot")
                                    }
                                    continue
                                }
                                if (line.startsWith("SNAP_KEYS")) {
                                    Diagnostics.log(applicationContext, "power + volume down pressed")
                                    Diagnostics.keepPhoneLog(applicationContext, svc)
                                    continue
                                }
                                if (line.startsWith("SNAP_TRIGGER")) {
                                    val parts = line.trim().split(Regex("\\s+"))
                                    val source = parts.getOrNull(1) ?: "log"
                                    val uid = parts.getOrNull(2)
                                    // A log line alone is not proof of a screenshot: any app can write
                                    // one. Only system emitters (or system apps such as vendor
                                    // screenshot services) are trusted.
                                    if (source == "log" && !isTrustedLogUid(applicationContext, uid)) {
                                        Log.i(TAG, "Ignoring log trigger from untrusted uid $uid")
                                        Diagnostics.log(applicationContext, "trigger ignored: not from a system app, tag=${parts.getOrNull(3)}")
                                        continue
                                    }
                                    Log.i(TAG, "Trigger received ($source uid=$uid)")
                                    Diagnostics.log(applicationContext, "trigger $source" + (parts.getOrNull(3)?.let { " tag=$it" } ?: ""))
                                    Diagnostics.keepPhoneLog(applicationContext, svc)
                                    // ColorOS emits the first event from system_server, then a separate
                                    // result from the screenshot package. Cooldown suppresses its second trigger.
                                    val fromSystemCapture = source=="keys" || uid=="1000" || uid=="system" ||
                                        (uid!=null && parseUid(uid)?.let{it==colorScreenshotUid}==true)
                                    scope.launch {
                                        if(generation==epoch && !capturing && pm.isInteractive && !keyguard.isKeyguardLocked){
                                            shotJob=launch{onScreenshotDetected(svc,fromSystemCapture)}
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    // Also a CancellationException, but only the helper was slow: try again, do not end the job.
                    Log.w(TAG, "the helper did not answer in time, trying again")
                    Diagnostics.log(applicationContext, "watcher: helper did not answer in time")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "watch error", e)
                    Diagnostics.log(applicationContext, "watcher error: ${e.javaClass.simpleName} ${e.message}")
                } finally {
                    withContext(NonCancellable+Dispatchers.IO){
                        serial.withLock{runCatching{connection?.stopLogcat(token)}}
                    }
                    if(owner==token){owner=null;helper=null}
                }
                ensureActive()
                if(generation!=epoch)return@launch
                setState(this@LogcatWatcher, State.Waiting)
                if(connectedAt!=0L && SystemClock.elapsedRealtime()-connectedAt>60000)failures=0
                retry=true
                delay(Policy.backoff(failures++))
            }
            if(generation==epoch)watchJob = null
        }
    }

    private suspend fun onScreenshotDetected(svc: ICaptureService,fromSystemCapture:Boolean) {
        if (capturing || LongScroll.running || RegionPin.active) return
        capturing = true
        val detectedAt = SystemClock.elapsedRealtime()
        try {
            val screen = withContext(Dispatchers.IO) {
                runCatching { svc.inspectScreen() }.getOrElse { "secure=false reason=${it.javaClass.simpleName}" }
            }
            if(ShadeCheck.isShade(screen)) {
                if(!fromSystemCapture)return
                Log.i(TAG,"Checking native panel result")
                // Successful native screenshots never enter this branch's save path.
                val until=detectedAt+750
                while(!ShadeCheck.refused(detectedAt,shadeFailure) && SystemClock.elapsedRealtime()<until) delay(35)
                if(ShadeCheck.refused(detectedAt,shadeFailure) && SystemClock.elapsedRealtime()-detectedAt<1600) {
                    shadeFailure=0L
                    Diagnostics.log(applicationContext,"system refused screenshot with panel open")
                    val shot=SnapClient.snap(applicationContext,expectedShade=screen)
                    if(shot.message.isNotEmpty())SnapNotifier.show(applicationContext,shot)
                    else Log.i(TAG,"Panel state changed, cancelled")
                } else Log.i(TAG,"No current panel refusal")
                return
            }
            Diagnostics.logScreen(applicationContext, screen)
            val secure = screen.startsWith("secure=true")
            if (!secure) {
                Log.i(TAG, "Top window is not secure, skipping")
                // DRM video is protected without FLAG_SECURE, so the phone's own screenshot fails and
                // the user would see nothing at all. Explain it, only if that refusal was just logged.
                delay(REFUSAL_WAIT_MS)
                if (lastRefusedAt >= detectedAt - REFUSAL_WAIT_MS) {
                    Log.i(TAG, "The phone's own screenshot was refused, probably protected video")
                    SnapNotifier.show(applicationContext, SnapClient.SnapResult(getString(R.string.error_protected_video)))
                }
                return
            }
            delay(300)
            SnapNotifier.show(applicationContext, SnapClient.snap(applicationContext))
        } catch (e: Exception) {
            Log.e(TAG, "auto-capture failed", e)
            Diagnostics.log(applicationContext, "auto-capture failed: ${e.javaClass.simpleName}")
        } finally {
            capturing = false
        }
    }

    /** Numeric uids (or u0_a123 names) are trusted only when they belong to a system package. */
    private fun isTrustedLogUid(context: Context, token: String?): Boolean {
        if (token == null) return false
        val uid = parseUid(token) ?: return token in SYSTEM_USERS
        if (uid <= 1003) return true
        trustedUids[token]?.let { return it }
        val pm = context.packageManager
        val packages = pm.getPackagesForUid(uid)
        val trusted = packages?.any { pkg ->
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            info != null &&
                (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        } ?: false
        trustedUids[token] = trusted
        return trusted
    }

    /** logcat -v uid prints either the numeric uid or a username such as u0_a237. */
    private fun parseUid(token: String): Int? {
        token.toIntOrNull()?.let { return it }
        val match = Regex("^u(\\d+)_a(\\d+)$").find(token) ?: return null
        val user = match.groupValues[1].toInt()
        val app = match.groupValues[2].toInt()
        return user * 100_000 + 10_000 + app
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.channel_watcher), NotificationManager.IMPORTANCE_LOW),
        )
        val status = SnapClient.status()
        val (title, text, tapIntent) = when {
            state == State.Sleeping -> Triple("SnapPlus · 休眠中","解锁后自动恢复监听",Intent(this,MainActivity::class.java))
            state == State.Active && keysOnly -> Triple("SnapPlus · 仅按键","极致省电 · 仅监听截屏组合键",Intent(this,MainActivity::class.java))
            state == State.Active ->
                Triple(getString(R.string.watcher_active_title), getString(R.string.watcher_active_text), Intent(this, MainActivity::class.java))
            status == SnapClient.Status.NeedsPermission ->
                Triple(getString(HelperAccess.text(R.string.watcher_permission_title)), getString(R.string.watcher_permission_text), Intent(this, MainActivity::class.java))
            status == SnapClient.Status.NotRunning ->
                Triple(getString(HelperAccess.text(R.string.watcher_waiting_title)), getString(HelperAccess.text(R.string.watcher_waiting_text)), HelperAccess.fixIntent(this))
            else ->
                Triple(getString(R.string.watcher_starting_title), getString(HelperAccess.text(R.string.watcher_starting_text)), Intent(this, MainActivity::class.java))
        }
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, LogcatWatcher::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(this, 0, tapIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_watch)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.action_turn_off), stop).build())
            .build()
    }

    enum class State { Off, Waiting, Sleeping, Active }

    companion object {
        private const val TAG = "SecureSnap"
        /** Cached decision for numeric log uids; package flags do not change while we run. */
        private val trustedUids = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        /** Usernames logcat prints for OS daemons (apps print numbers or u0_a123). */
        private val SYSTEM_USERS = setOf(
            "root", "system", "shell", "radio", "graphics", "media", "audioserver", "cameraserver",
            "bluetooth", "wifi", "nfc", "keystore", "netd", "zygote", "surfaceflinger", "installd", "logd",
        )
        // Extended regex for logcat -e, matched on every tag. Each part must record a screenshot being taken;
        // never match the bare word "screenshot", because every brand also logs it for other reasons.
        // Stock Android and Samsung 14-17: "Processing screenshot data", once per screenshot. OPPO:
        // takeScreenshot, "start screenshot: #<id>", SCREEN_SHOT (keep the ": #", Samsung logs
        // "ColorFade start screenshot" when the screen turns off). Xiaomi: takeScreenshot. The helper also reports the
        // power + volume-down key combo, so brands that log none of these still work with the buttons.
        private const val TRIGGER =
            "Processing screenshot data|takeScreenshot|start screenshot: #|SCREEN_SHOT|" + CaptureService.CAPTURE_REFUSED
        private const val REFUSAL_WAIT_MS = 600L
        private const val ACTION_STOP = "com.zeshan.securesnap.STOP_WATCHER"
        private const val CHANNEL_ID = "watcher"
        private const val NOTIFICATION_ID = 2
        private const val PREFS = "settings"
        private const val KEY_ENABLED = "watcher_enabled"

        /** What the watcher is doing right now; Compose screens recompose when it changes. */
        var state by mutableStateOf(State.Off)
            private set

        val running get() = state != State.Off
        private val serial=Mutex()
        private val cleanup=CoroutineScope(Dispatchers.IO+SupervisorJob())
        var keysOnly by mutableStateOf(false)
            private set
        fun powerChanged(){instance?.refresh()}

        private fun setState(service: LogcatWatcher, new: State) {
            if (state == new) return
            PowerStats.checkpoint(service,next=new)
            state = new
            Diagnostics.log(service, "watcher $new")
            service.getSystemService(NotificationManager::class.java).let {
                if (new != State.Off) it.notify(NOTIFICATION_ID, service.buildNotification())
            }
            WatcherTileService.refresh()
            WatcherWidget.refresh(service)
        }

        /** The user's choice. Only start/stop/toggle change it; nothing turns it back on by itself. */
        fun isEnabled(context: Context) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

        private fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
            WatcherTileService.refresh()
            WatcherWidget.refresh(context)
        }

        fun start(context: Context) {
            setEnabled(context, true)
            context.startForegroundService(Intent(context, LogcatWatcher::class.java))
        }

        fun stop(context: Context) {
            recoveredAt=-10000L
            setEnabled(context, false)
            context.stopService(Intent(context, LogcatWatcher::class.java))
        }

        private var instance: LogcatWatcher? = null
        private var recoveredAt=-10000L
        private var attemptedAt=-10000L
        internal fun interrupted(c:Context)=isEnabled(c) && instance==null
        // A tile can be rebound in a fresh process after the ROM discarded the task.
        // Only restore an enabled foreground notification. Never schedule background relaunches.
        internal fun panelVisible(c:Context) {
            instance?.let { it.refresh(); return }
            if(!interrupted(c))return
            val now=SystemClock.elapsedRealtime()
            if(now-attemptedAt<4000L || !c.getSystemService(PowerManager::class.java).isInteractive)return
            if(c.getSystemService(KeyguardManager::class.java).isKeyguardLocked)return
            attemptedAt=now
            val last=runCatching{c.getSystemService(android.app.ActivityManager::class.java)
                .getHistoricalProcessExitReasons(c.packageName,0,1).firstOrNull()?.reason}.getOrNull()
            if(last==android.app.ApplicationExitInfo.REASON_USER_REQUESTED ||
                last==android.app.ApplicationExitInfo.REASON_USER_STOPPED)return
            if(resumeIfEnabled(c))recoveredAt=now
        }

        /** The user switched between our own helper and Shizuku. */
        fun accessChanged() {
            val watcher = instance ?: return
            // Start over: the running job may still be waiting for an answer from the way just left.
            watcher.suspendReader()
            setState(watcher, State.Waiting)
            watcher.refresh()
        }

        /** After a reboot or app update: brings the watcher back only if the user left it on. */
        fun resumeIfEnabled(context: Context):Boolean {
            if(!isEnabled(context))return false
            return runCatching{
                context.startForegroundService(Intent(context, LogcatWatcher::class.java))!=null
            }.getOrDefault(false)
        }

        /**
         * Tile and widget entry point. Returns where to send the user when the watcher was just
         * turned on but can't run yet (Shizuku stopped or permission missing), otherwise null.
         */
        fun toggle(context: Context): Intent? {
            if (isEnabled(context)) {
                if(interrupted(context)){
                    recoveredAt=-10000L
                    if(!resumeIfEnabled(context))return Intent(context,MainActivity::class.java)
                }else if(SystemClock.elapsedRealtime()-recoveredAt<2500L){
                    // A tap on the old tile during a cold rebind should not undo that recovery.
                    recoveredAt=-10000L
                    android.widget.Toast.makeText(context,"已恢复监听服务",android.widget.Toast.LENGTH_SHORT).show()
                }else stop(context)
                return null
            }
            if(runCatching{start(context)}.isFailure)return Intent(context,MainActivity::class.java)
            return when (SnapClient.status()) {
                SnapClient.Status.NotRunning -> HelperAccess.fixIntent(context)
                SnapClient.Status.NeedsPermission -> Intent(context, MainActivity::class.java)
                SnapClient.Status.Ready -> null
            }
        }
    }
}
