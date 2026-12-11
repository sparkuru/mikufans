package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.export.ExportEngine
import im.majo.mikufans.feats.export.ExportInterruptResult
import im.majo.mikufans.feats.from
import im.majo.mikufans.feats.getObjectField
import im.majo.mikufans.feats.hook.SkipVideoAdInternational3204
import im.majo.mikufans.feats.hookAfter
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Adds a module-owned export action to the ordinary 3.20.4 details page.
 *
 * The entry is installed only after the host builds its own `MenuService`, which
 * proves both the page type and the availability of the current aid/bvid/cid/title
 * accessors. The button is inserted next to the host's overflow icon and only opens a
 * module dialog; it never rewrites the server-driven host menu. Any missing class,
 * constructor, field or accessor leaves the host untouched.
 */
class VideoExportHook(env: RoamingEnv) : BaseRoamingHook(env) {
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val installing: MutableSet<Activity> = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Activity, Boolean>()),
    )
    private val leftoverReported = AtomicBoolean(false)
    private val lifecycleRegistered = AtomicBoolean(false)

    /** Per-page service instances so split-screen pages never share an identity. */
    private val menuServices: MutableMap<Activity, WeakReference<Any>> =
        Collections.synchronizedMap(WeakHashMap<Activity, WeakReference<Any>>())

    @Volatile
    private var identityReader: ArchiveIdentity? = null

    /**
     * Reads the part the player is actually on. The archive repository keeps the first
     * part's cid even after an in-page part switch, so the playing part must come from
     * the player context; the repository stays the fallback when no player exists yet.
     */
    @Volatile
    private var playerIdentity: SkipVideoAdInternational3204? = null

    @Volatile
    private var flow: ExportFlow? = null

    override fun startHook() {
        if (env.packageName != HOST_PACKAGE || env.processName != env.packageName) return
        if (!ModuleSettings.isVideoExportEnabled(prefs)) {
            log("VideoExport skipped: disabled by setting")
            return
        }
        if (!isSupportedVersion()) {
            log("VideoExport skipped: unsupported host version")
            return
        }
        val repositoryType = ARCHIVE_REPOSITORY.from(classLoader)
        val serviceType = MENU_SERVICE.from(classLoader)
        if (repositoryType == null || serviceType == null) {
            log("VideoExport skipped: host classes unavailable")
            return
        }
        val reader = ArchiveIdentity.resolve(repositoryType)
        if (reader == null) {
            log("VideoExport skipped: archive accessors unavailable")
            return
        }
        // The host version is pinned, so prefer its single Dagger constructor. If a
        // future build adds overloads, the widest one is the injection constructor;
        // the capture below still validates the activity and repository before use.
        val declared = serviceType.declaredConstructors
        val constructor = if (declared.size == 1) {
            declared[0]
        } else {
            declared.maxByOrNull { candidate -> candidate.parameterCount }
        }
        if (constructor == null) {
            log("VideoExport skipped: menu service constructor unavailable")
            return
        }
        identityReader = reader
        playerIdentity = SkipVideoAdInternational3204.resolve(classLoader)
        flow = ExportFlow(env, mainHandler)
        runCatching {
            constructor.isAccessible = true
            env.hookAfter(constructor) { param ->
                runCatching { onMenuServiceCreated(param.thisObject) }
                    .onFailure { error -> log("VideoExport capture failed: ${error.javaClass.simpleName}", null) }
            }
        }.onFailure { error ->
            log("VideoExport skipped: constructor hook failed", error)
            return
        }
        registerPageLifecycle()
        log("startHook: VideoExport, methods=1")
    }

    /**
     * Re-binds the running job's dialog when an ordinary details page is resumed.
     *
     * The host rebuilds that page on rotation or when the user returns to it, and the
     * new instance starts without the dialog. Only the dialog is recreated: stopping or
     * destroying a page drops its dialog and never cancels the job, which keeps running
     * on its own thread and is reported through the persisted state and the result toast.
     * Stopping also keeps the dialog window out of the host's page teardown.
     */
    private fun registerPageLifecycle() {
        if (lifecycleRegistered.get()) return
        val application = (env.hostContext.applicationContext as? Application)
            ?: (env.hostContext as? Application)
            ?: return
        val callbacks = object : PageLifecycleCallbacks() {
            override fun onActivityResumed(activity: Activity) {
                if (activity.javaClass.name != DETAILS_ACTIVITY) return
                runCatching { flow?.attachProgress(activity) }
                    .onFailure { error ->
                        log("VideoExport progress rebind failed: ${error.javaClass.simpleName}", null)
                    }
            }

            override fun onActivityStopped(activity: Activity) {
                if (activity.javaClass.name != DETAILS_ACTIVITY) return
                runCatching { flow?.detachProgress(activity) }
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (activity.javaClass.name != DETAILS_ACTIVITY) return
                runCatching { flow?.detachProgress(activity) }
            }
        }
        runCatching { application.registerActivityLifecycleCallbacks(callbacks) }
            .onSuccess { lifecycleRegistered.set(true) }
            .onFailure { error ->
                log("VideoExport lifecycle registration failed", error)
            }
    }

    /**
     * The playing part's aid/cid, or null when no player is present yet.
     *
     * The host's archive repository keeps the first part's identity after an in-page
     * switch, so only the player context can say which part is on screen now. The seek
     * widget is already part of the player controls; reading it is passive.
     */
    private fun currentPartIdentity(activity: Activity): Pair<Long, Long>? {
        val widgetType = PLAYER_SEEK_WIDGET.from(classLoader) ?: return null
        val widget = findViewOfType(activity.window?.decorView, widgetType) ?: return null
        val helper = playerIdentity ?: return null
        val snapshot = helper.snapshot(widget) ?: return null
        if (snapshot.aid <= 0L || snapshot.cid <= 0L) return null
        return snapshot.aid to snapshot.cid
    }

    private fun findViewOfType(view: View?, type: Class<*>): Any? {
        if (view == null) return null
        if (type.isInstance(view)) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findViewOfType(view.getChildAt(index), type)?.let { return it }
            }
        }
        return null
    }

    private fun isSupportedVersion(): Boolean {
        val info = runCatching {
            env.hostContext.packageManager.getPackageInfo(env.packageName, 0)
        }.getOrNull() ?: return false
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return info.versionName == HOST_VERSION_NAME && versionCode == HOST_VERSION_CODE
    }

    private fun onMenuServiceCreated(instance: Any?) {
        val service = instance ?: return
        val reader = identityReader ?: return
        val activity = service.getObjectField(ACTIVITY_FIELD) as? Activity
        activity ?: return
        if (activity.javaClass.name != DETAILS_ACTIVITY) return
        val repository = service.getObjectField(REPOSITORY_FIELD)
        repository ?: return
        if (!reader.accepts(repository)) return

        menuServices[activity] = WeakReference(service)
        flow?.prepare(activity)
        installEntry(activity)
        // The menu service is rebuilt with the page, so this path also restores the
        // dialog when the page was recreated instead of only resumed.
        flow?.attachProgress(activity)
        reportLeftoverState()
    }

    private fun installEntry(activity: Activity) {
        if (!installing.add(activity)) return
        scheduleInstall(activity, 0)
    }

    private fun scheduleInstall(activity: Activity, attempt: Int) {
        if (!isActivityAlive(activity)) {
            installing.remove(activity)
            return
        }
        val decor = activity.window?.decorView
        if (decor == null) {
            installing.remove(activity)
            return
        }
        decor.postDelayed({
            runCatching {
                if (!isActivityAlive(activity)) {
                    installing.remove(activity)
                    return@runCatching
                }
                if (addEntryView(activity)) {
                    installing.remove(activity)
                } else if (attempt < MAX_INSTALL_ATTEMPTS) {
                    scheduleInstall(activity, attempt + 1)
                } else {
                    installing.remove(activity)
                    log("VideoExport entry not found in toolbar")
                }
            }.onFailure { error ->
                installing.remove(activity)
                log("VideoExport entry injection failed: ${error.javaClass.simpleName}", null)
            }
        }, if (attempt == 0) 0L else INSTALL_RETRY_MS)
    }

    private fun addEntryView(activity: Activity): Boolean {
        val root = activity.window?.decorView ?: return false
        if (root.findViewWithTag<View>(EXPORT_ENTRY_TAG) != null) return true
        val overflowId = root.resources.getIdentifier(OVERFLOW_ID_NAME, "id", activity.packageName)
        if (overflowId == 0) return false
        val overflow = root.findViewById<View>(overflowId)
        overflow ?: return false
        val parent = overflow.parent as? ViewGroup ?: return false
        if (parent.findViewWithTag<View>(EXPORT_ENTRY_TAG) != null) return true

        val size = exportEntrySize(
            neighborWidth = overflow.width.takeIf { it > 0 } ?: overflow.measuredWidth,
            neighborHeight = overflow.height.takeIf { it > 0 } ?: overflow.measuredHeight,
            fallback = dp(activity, FALLBACK_ENTRY_SIZE_DP),
        )
        val view = buildExportEntryView(activity, env, size) { openExportMenu(activity) }
        view ?: return false
        val index = parent.indexOfChild(overflow) + 1
        parent.addView(view, index, ViewGroup.LayoutParams(size, size))
        return true
    }

    private fun openExportMenu(activity: Activity) {
        if (!isActivityAlive(activity)) return
        if (ExportJobs.isRunning()) {
            // Bring back this page's progress dialog instead of only refusing the trigger.
            if (flow?.attachProgress(activity) == true) return
            toast(ExportMessages.BUSY)
            return
        }
        val service = menuServices[activity]?.get()
        val repositoryIdentity = service?.let { current -> identityReader?.read(current) }
        if (repositoryIdentity == null) {
            toast(ExportMessages.IDENTITY_UNAVAILABLE)
            return
        }
        // The archive repository is a snapshot of the video's first part; the player
        // knows the part that is actually on screen after a switch.
        val identity = currentPartIdentity(activity)
            ?.let { (aid, cid) -> repositoryIdentity.copy(aid = aid, cid = cid) }
            ?: repositoryIdentity
        flow?.showExportMenu(activity, identity)
    }

    /**
     * A record can only be stale when no job runs in this process. Closing it before
     * the user starts another export keeps the single slot usable after a killed host.
     */
    private fun reportLeftoverState() {
        if (!leftoverReported.compareAndSet(false, true)) return
        if (ExportJobs.isRunning()) return
        Thread({
            val result = runCatching {
                ExportEngine.stateStore(env.hostContext).markInterrupted(System.currentTimeMillis())
            }.getOrDefault(ExportInterruptResult.FAILED)
            if (result == ExportInterruptResult.MARKED || result == ExportInterruptResult.CLEARED) {
                toast(ExportMessages.LAST_UNFINISHED)
            }
        }, "mikufans-export-recovery").start()
    }

    private fun toast(message: String) {
        mainHandler.post {
            runCatching { Toast.makeText(env.hostContext, message, Toast.LENGTH_LONG).show() }
        }
    }

    private companion object {
        const val HOST_PACKAGE = "com.bilibili.app.in"
        const val HOST_VERSION_NAME = "3.20.4"
        const val HOST_VERSION_CODE = 8_230_800L
        const val MENU_SERVICE = "com.bilibili.ship.theseus.united.page.toolbar.MenuService"
        const val ARCHIVE_REPOSITORY = "com.bilibili.ship.theseus.united.page.view.a"
        const val DETAILS_ACTIVITY = "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity"
        const val ACTIVITY_FIELD = "b"
        const val REPOSITORY_FIELD = "d"
        const val OVERFLOW_ID_NAME = "toolbar_action_overflow"
        const val PLAYER_SEEK_WIDGET = "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3"
        const val FALLBACK_ENTRY_SIZE_DP = 32
        const val MAX_INSTALL_ATTEMPTS = 40
        const val INSTALL_RETRY_MS = 150L
    }
}
