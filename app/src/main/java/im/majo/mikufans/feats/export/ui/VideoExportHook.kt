package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.app.Application
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.ViewTreeObserver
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
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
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
    private val resumed = Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())
    private val leftoverReported = AtomicBoolean(false)
    private val lifecycleRegistered = AtomicBoolean(false)

    /** Per-page service instances so split-screen pages never share an identity. */
    private val menuServices: MutableMap<Activity, WeakReference<Any>> =
        Collections.synchronizedMap(WeakHashMap<Activity, WeakReference<Any>>())

    /**
     * Per-page native-control watchers. The listener holds only weak references, and the
     * entry is removed when its page is destroyed, so a rebuilt page cannot leak the
     * previous decor.
     */
    private val controlWatchers: MutableMap<Activity, ControlBinding> =
        Collections.synchronizedMap(WeakHashMap<Activity, ControlBinding>())
    private val pendingChecks: MutableMap<Activity, Runnable> =
        Collections.synchronizedMap(WeakHashMap<Activity, Runnable>())
    private val lastBindMs: MutableMap<Activity, Long> =
        Collections.synchronizedMap(WeakHashMap<Activity, Long>())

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
        val exportEnabled = ModuleSettings.isVideoExportEnabled(prefs)
        if (!exportEnabled && !prefs.getBoolean(ModuleSettings.KEY_LOCAL_API_ENABLED, false)) {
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
        if (exportEnabled) flow = ExportFlow(env, mainHandler)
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
        if (lifecycleRegistered.get()) activeHook = WeakReference(this)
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
                resumed.add(activity)
                runCatching { flow?.attachProgress(activity) }
                    .onFailure { error ->
                        log("VideoExport progress rebind failed: ${error.javaClass.simpleName}", null)
                    }
                startPendingCheck(activity)
            }

            override fun onActivityPaused(activity: Activity) {
                resumed.remove(activity)
                stopPendingCheck(activity)
            }

            override fun onActivityStopped(activity: Activity) {
                if (activity.javaClass.name != DETAILS_ACTIVITY) return
                stopPendingCheck(activity)
                runCatching { flow?.detachProgress(activity) }
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (activity.javaClass.name != DETAILS_ACTIVITY) return
                stopPendingCheck(activity)
                lastBindMs.remove(activity)
                runCatching { flow?.detachProgress(activity) }
                removeControlWatcher(activity)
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
        if (flow == null) return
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

    /**
     * Resolves the two independent native control bars once per binding:
     * the `nav_top_bar` right action group (listen/cast/overflow) and the
     * expanded `video_area`/`control_container` player widget. Missing anchors
     * return null, leaving the host untouched.
     */
    private fun resolveControlViews(activity: Activity, root: View): ControlViews? {
        val res = root.resources
        val pkg = activity.packageName
        fun id(name: String): Int = res.getIdentifier(name, "id", pkg)
        val overflowId = id(OVERFLOW_ID_NAME)
        val videoAreaId = id(VIDEO_AREA_ID_NAME)
        val controlId = id(CONTROL_CONTAINER_ID_NAME)
        val playWidgetId = id(PLAYER_PLAY_WIDGET_ID_NAME)
        val seekWidgetId = id(PLAYER_SEEK_WIDGET_ID_NAME)
        if (overflowId == 0 || videoAreaId == 0 || controlId == 0 || playWidgetId == 0) return null
        val overflow = root.findViewById<View>(overflowId) ?: return null
        val videoArea = root.findViewById<View>(videoAreaId) ?: return null
        val control = videoArea.findViewById<View>(controlId) ?: return null
        val playerWidget = control.findViewById<View>(playWidgetId)
            ?: control.findViewById<View>(seekWidgetId)
            ?: return null
        return ControlViews(overflow, playerWidget)
    }

    private fun addEntryView(activity: Activity): Boolean {
        val root = activity.window?.decorView ?: return false
        val views = resolveControlViews(activity, root) ?: return false
        val parent = views.overflow.parent as? ViewGroup ?: return false
        // Only inspect the anchor's own action group (a few children), never the whole tree.
        var existing: View? = null
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            if (child.getTag() == EXPORT_ENTRY_TAG) {
                existing = child
                break
            }
        }
        val entry = existing ?: buildExportEntryView(activity, env, views.overflow) { openExportMenu(activity) }
            ?: return false
        if (existing == null) {
            // Start hidden so the action never flashes before native state is confirmed.
            entry.visibility = View.GONE
            parent.addView(entry, parent.indexOfChild(views.overflow).coerceAtLeast(0))
        }
        registerControlWatcher(activity, root, views, entry)
        syncBinding(activity, controlWatchers[activity])
        return true
    }

    /**
     * Synchronises on each pre-draw frame with cached weak references only.
     *
     * `OnPreDrawListener` catches INVISIBLE→VISIBLE and alpha animations that do
     * not always invalidate global layout or scroll listeners. It never requests
     * layout and always returns true. Visibility is decided from two independent
     * host states: the `nav_top_bar` right action group (where the button sits
     * between cast and more) and the expanded `control_container` player widget
     * actually on screen below that toolbar in the same window. No comment tab,
     * playback state, collapsed title, hardcoded coordinates or colour sampling
     * is used. The listener is removed with the page in [removeControlWatcher].
     */
    private fun registerControlWatcher(
        activity: Activity,
        root: View,
        views: ControlViews,
        entry: View,
    ) {
        removeControlWatcher(activity)
        val observer = root.viewTreeObserver
        if (!observer.isAlive) return
        val activityRef = WeakReference(activity)
        val binding = ControlBinding(
            root = WeakReference(root),
            overflow = WeakReference(views.overflow),
            entry = WeakReference(entry),
            playerWidget = WeakReference(views.playerWidget),
        )
        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            syncBinding(activityRef.get(), binding)
            true
        }
        observer.addOnPreDrawListener(preDrawListener)
        binding.preDrawListener = preDrawListener
        controlWatchers[activity] = binding
        syncBinding(activity, binding)
    }

    /** Single-pass sync from cached weak refs; reusable rects, no tree traversal. */
    private fun syncBinding(activity: Activity?, binding: ControlBinding?) {
        if (activity == null || !isActivityAlive(activity) || binding == null) return
        val root = binding.root.get() ?: return
        val overflow = binding.overflow.get()
        val entry = binding.entry.get()
        val playerWidget = binding.playerWidget.get()
        // A cached weak ref can stay alive after the host detaches its old view.
        if (overflow == null || entry == null || playerWidget == null ||
            !isAttachedToDecor(overflow, root) ||
            !isAttachedToDecor(entry, root) ||
            !isAttachedToDecor(playerWidget, root)
        ) {
            entry?.visibility = View.GONE
            requestRebind(activity)
            return
        }
        val parent = overflow.parent as? ViewGroup ?: run {
            entry.visibility = View.GONE
            return
        }
        removeLocalDuplicate(parent, entry)
        val overflowChildIndex = parent.indexOfChild(overflow)
        val entryChildIndex = parent.indexOfChild(entry)
        val entryAttached = entry.parent === parent
        val hostOverflowIndex = overflowChildIndex - if (entryChildIndex in 0 until overflowChildIndex) 1 else 0
        val target = ExportEntryControl.targetIndex(
            hostOverflowIndex,
            parent.childCount - if (entryAttached) 1 else 0,
        )
        if (ExportEntryControl.needsPlacement(target, entryAttached, entryChildIndex)) {
            (entry.parent as? ViewGroup)?.removeView(entry)
            parent.addView(entry, target!!)
        }
        val toolbarAnchorVisible = isChainVisible(overflow, root)
        val toolbarAnchorOnScreen = isOnScreen(overflow, binding.toolbarRect)
        val toolbarAlpha = effectiveAlpha(overflow, root)
        val playerWidgetVisible = isChainVisible(playerWidget, root)
        val playerWidgetOnScreen = isOnScreen(playerWidget, binding.playerRect)
        val playerAlpha = effectiveAlpha(playerWidget, root)
        val belowToolbar = playerWidgetOnScreen &&
            toolbarAnchorOnScreen &&
            binding.playerRect.top >= binding.toolbarRect.bottom
        val toolbar = ExportEntryControl.toolbarReady(toolbarAnchorVisible, toolbarAnchorOnScreen, toolbarAlpha)
        val player = ExportEntryControl.playerReady(
            playerWidgetVisible,
            playerWidgetOnScreen,
            playerAlpha,
            belowToolbar,
        )
        val shown = toolbar && player
        if (entry.visibility != (if (shown) View.VISIBLE else View.GONE)) {
            entry.visibility = if (shown) View.VISIBLE else View.GONE
        }
        logStateIfChanged(binding, toolbar, player, shown)
    }

    /** Sparse boolean-only diagnostics on state transitions, never identity or text. */
    private fun logStateIfChanged(binding: ControlBinding, toolbar: Boolean, player: Boolean, shown: Boolean) {
        if (binding.lastToolbar == toolbar && binding.lastPlayer == player && binding.lastShown == shown) return
        binding.lastToolbar = toolbar
        binding.lastPlayer = player
        binding.lastShown = shown
        log("VideoExport entry state: toolbar=$toolbar player=$player shown=$shown")
    }

    private fun removeLocalDuplicate(parent: ViewGroup, keep: View) {
        for (index in parent.childCount - 1 downTo 0) {
            val child = parent.getChildAt(index)
            if (child !== keep && child.getTag() == EXPORT_ENTRY_TAG) parent.removeViewAt(index)
        }
    }

    /** Throttled async rebind for late-created or rebuilt host views; never re-enters pre-draw. */
    private fun requestRebind(activity: Activity) {
        val now = System.currentTimeMillis()
        val last = lastBindMs[activity] ?: 0L
        if (now - last < REBIND_INTERVAL_MS || !installing.add(activity)) return
        lastBindMs[activity] = now
        mainHandler.post {
            try {
                if (isActivityAlive(activity)) addEntryView(activity)
            } finally {
                installing.remove(activity)
            }
        }
    }

    /** Keeps trying to bind while the page is on screen; host player widgets can appear late. */
    private fun startPendingCheck(activity: Activity) {
        if (pendingChecks.containsKey(activity)) return
        val check = object : Runnable {
            override fun run() {
                if (!isActivityAlive(activity) || !resumed.contains(activity)) {
                    stopPendingCheck(activity)
                    return
                }
                if (!hasLiveBinding(activity)) {
                    runCatching { addEntryView(activity) }
                }
                mainHandler.postDelayed(this, PENDING_CHECK_INTERVAL_MS)
            }
        }
        pendingChecks[activity] = check
        mainHandler.postDelayed(check, PENDING_CHECK_INTERVAL_MS)
    }

    private fun stopPendingCheck(activity: Activity) {
        val check = pendingChecks.remove(activity) ?: return
        mainHandler.removeCallbacks(check)
    }

    private fun hasLiveBinding(activity: Activity): Boolean {
        val binding = controlWatchers[activity] ?: return false
        val root = binding.root.get() ?: return false
        val overflow = binding.overflow.get() ?: return false
        val entry = binding.entry.get() ?: return false
        val player = binding.playerWidget.get() ?: return false
        return isAttachedToDecor(overflow, root) &&
            isAttachedToDecor(entry, root) &&
            isAttachedToDecor(player, root)
    }

    private fun isAttachedToDecor(view: View, root: View): Boolean {
        var current: ViewParent? = view.parent
        while (current != null) {
            if (current === root) return true
            current = current.parent
        }
        return false
    }

    private fun isChainVisible(view: View, root: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current.visibility != View.VISIBLE) return false
            if (current === root) return true
            current = current.parent as? View
        }
        return false
    }

    private fun effectiveAlpha(view: View, root: View): Float {
        var alpha = 1f
        var current: View? = view
        while (current != null) {
            alpha *= current.alpha
            if (current === root) break
            current = current.parent as? View
        }
        return alpha
    }

    /** Fills [rect] with the on-screen bounds; avoids per-frame allocations. */
    private fun isOnScreen(view: View?, rect: Rect): Boolean {
        if (view == null || !view.isShown) return false
        return view.getGlobalVisibleRect(rect) && !rect.isEmpty
    }

    private fun removeControlWatcher(activity: Activity) {
        val binding = controlWatchers.remove(activity) ?: return
        val root = binding.root.get() ?: return
        val listener = binding.preDrawListener ?: return
        runCatching {
            val observer = root.viewTreeObserver
            if (!observer.isAlive) return@runCatching
            observer.removeOnPreDrawListener(listener)
        }
    }

    private class ControlViews(
        val overflow: View,
        val playerWidget: View,
    )

    private class ControlBinding(
        val root: WeakReference<View>,
        val overflow: WeakReference<View>,
        val entry: WeakReference<View>,
        val playerWidget: WeakReference<View>,
    ) {
        val toolbarRect = Rect()
        val playerRect = Rect()
        var preDrawListener: ViewTreeObserver.OnPreDrawListener? = null
        var lastToolbar: Boolean? = null
        var lastPlayer: Boolean? = null
        var lastShown: Boolean? = null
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
        // A backgrounded job killed with the host leaves its ongoing notification
        // behind; no job runs now, so remove it before the stale-state notice.
        ExportNotification.cancelStale(env.hostContext)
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

    private fun requestOnMain(bvid: String, reply: CompletableFuture<String>): String? {
        if (!ModuleSettings.isVideoExportEnabled(prefs)) return "disabled"
        val export = flow ?: return "not_ready"
        if (export.isBusy()) return "busy"
        val activity = resumed.singleOrNull { isActivityAlive(it) && it.hasWindowFocus() }
            ?: return "not_ready"
        val service = menuServices[activity]?.get() ?: return "not_ready"
        val archive = identityReader?.read(service) ?: return "not_ready"
        if (archive.bvid != bvid) return "video_mismatch"
        val part = currentPartIdentity(activity)
        if (part != null && part.first != archive.aid) return "video_mismatch"
        val identity = if (part == null) archive else archive.copy(cid = part.second)
        if (reply.isDone) return "not_ready"
        val dialog = export.showExportMenu(activity, identity) ?: return "not_ready"
        if (!dialog.isShowing) return "not_ready"
        // A timeout during show() must not leave a prompt behind.
        if (!reply.complete("confirmation_required")) dialog.dismiss()
        return null
    }

    companion object {
        @Volatile
        private var activeHook: WeakReference<VideoExportHook>? = null

        /** Resolve the foreground archive on the UI thread. Only the immutable
         * protobuf is passed back to the API worker, never an Activity or View. */
        internal fun foregroundReply(bvid: String): Any? {
            val hook = activeHook?.get() ?: return null
            if (Looper.myLooper() == Looper.getMainLooper()) return null
            val result = CompletableFuture<Any?>()
            val read = Runnable {
                result.complete(runCatching {
                    val page = hook.resumed.singleOrNull { isActivityAlive(it) && it.hasWindowFocus() }
                        ?: return@runCatching null
                    val service = hook.menuServices[page]?.get() ?: return@runCatching null
                    val identity = hook.identityReader?.read(service) ?: return@runCatching null
                    if (identity.bvid != bvid) return@runCatching null
                    val playing = hook.currentPartIdentity(page)
                    if (playing != null && playing.first != identity.aid) return@runCatching null
                    service.getObjectField(REPOSITORY_FIELD)?.getObjectField("b")
                }.getOrNull())
            }
            if (!hook.mainHandler.post(read)) return null
            return try {
                result.get(1500, TimeUnit.MILLISECONDS)
            } catch (error: Exception) {
                hook.mainHandler.removeCallbacks(read)
                if (error is InterruptedException) Thread.currentThread().interrupt()
                null
            }
        }

        internal fun requestExportMenu(bvid: String): String {
            val hook = activeHook?.get() ?: return "not_ready"
            if (Looper.myLooper() == Looper.getMainLooper()) return "not_ready"
            val reply = CompletableFuture<String>()
            val request = Runnable {
                if (!reply.isDone) {
                    runCatching { hook.requestOnMain(bvid, reply) }.getOrDefault("not_ready")?.let { reply.complete(it) }
                }
            }
            if (!hook.mainHandler.post(request)) return "not_ready"
            return try {
                reply.get(1500, TimeUnit.MILLISECONDS)
            } catch (error: Exception) {
                reply.complete("not_ready")
                hook.mainHandler.removeCallbacks(request)
                if (error is InterruptedException) Thread.currentThread().interrupt()
                reply.getNow("not_ready")
            }
        }

        private const val HOST_PACKAGE = "com.bilibili.app.in"
        private const val HOST_VERSION_NAME = "3.20.4"
        private const val HOST_VERSION_CODE = 8_230_800L
        private const val MENU_SERVICE = "com.bilibili.ship.theseus.united.page.toolbar.MenuService"
        private const val ARCHIVE_REPOSITORY = "com.bilibili.ship.theseus.united.page.view.a"
        private const val DETAILS_ACTIVITY = "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity"
        private const val ACTIVITY_FIELD = "b"
        private const val REPOSITORY_FIELD = "d"
        private const val OVERFLOW_ID_NAME = "toolbar_action_overflow"
        private const val VIDEO_AREA_ID_NAME = "video_area"
        private const val CONTROL_CONTAINER_ID_NAME = "control_container"
        private const val PLAYER_PLAY_WIDGET_ID_NAME = "gemini_halfscreen_play"
        private const val PLAYER_SEEK_WIDGET_ID_NAME = "gemini_halfscreen_seekbar"
        private const val PLAYER_SEEK_WIDGET = "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3"
        private const val REBIND_INTERVAL_MS = 400L
        private const val PENDING_CHECK_INTERVAL_MS = 500L
        private const val MAX_INSTALL_ATTEMPTS = 40
        private const val INSTALL_RETRY_MS = 150L
    }
}
