package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.app.Application
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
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
     * Per-page comment-area watchers. The listener holds only weak references, and the
     * entry is removed when its page is destroyed, so a rebuilt page cannot leak the
     * previous decor.
     */
    private val commentWatchers: MutableMap<Activity, CommentWatcher> =
        Collections.synchronizedMap(WeakHashMap<Activity, CommentWatcher>())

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
            }

            override fun onActivityPaused(activity: Activity) {
                resumed.remove(activity)
            }

            override fun onActivityStopped(activity: Activity) {
                if (activity.javaClass.name != DETAILS_ACTIVITY) return
                runCatching { flow?.detachProgress(activity) }
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (activity.javaClass.name != DETAILS_ACTIVITY) return
                runCatching { flow?.detachProgress(activity) }
                removeCommentWatcher(activity)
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

    private fun addEntryView(activity: Activity): Boolean {
        val root = activity.window?.decorView ?: return false
        if (root.findViewWithTag<View>(EXPORT_ENTRY_TAG) != null) return true
        val overflowId = root.resources.getIdentifier(OVERFLOW_ID_NAME, "id", activity.packageName)
        if (overflowId == 0) return false
        val overflow = root.findViewById<View>(overflowId)
        overflow ?: return false
        val parent = overflow.parent as? ViewGroup ?: return false
        if (parent.findViewWithTag<View>(EXPORT_ENTRY_TAG) != null) return true

        val view = buildExportEntryView(activity, env, overflow) { openExportMenu(activity) }
        view ?: return false
        // The host keeps its overflow action rightmost; the module entry goes before it.
        val overflowIndex = parent.indexOfChild(overflow)
        val index = if (overflowIndex >= 0) overflowIndex else parent.childCount
        parent.addView(view, index)
        registerCommentWatcher(activity, root, view)
        return true
    }

    /**
     * Watches the details page for the host comment area.
     *
     * The host shows its comments in `comment_container` (observed) or a bottom sheet
     * (defensive); while either is on screen the export entry is hidden, and showing
     * the intro or video content restores it. Both layout and scroll changes are
     * observed: switching back to a cached pager page only scrolls the ViewPager and
     * does not run a fresh layout. Only the entry's visibility changes: a running task
     * and its dialog are untouched. The listeners are removed with the page in
     * [removeCommentWatcher].
     */
    private fun registerCommentWatcher(activity: Activity, root: View, entry: View) {
        // A rebuilt toolbar produces a new entry for the same page; replace the old
        // watcher so visibility updates reach the view that is actually attached.
        removeCommentWatcher(activity)
        val observer = root.viewTreeObserver
        if (!observer.isAlive) return
        val activityRef = WeakReference(activity)
        val rootRef = WeakReference(root)
        val entryRef = WeakReference(entry)
        val update = {
            val currentActivity = activityRef.get()
            val currentRoot = rootRef.get()
            val currentEntry = entryRef.get()
            if (currentActivity != null && currentRoot != null && currentEntry != null) {
                updateEntryVisibility(currentActivity, currentRoot, currentEntry)
            }
        }
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { update() }
        val scrollListener = ViewTreeObserver.OnScrollChangedListener { update() }
        observer.addOnGlobalLayoutListener(layoutListener)
        observer.addOnScrollChangedListener(scrollListener)
        commentWatchers[activity] = CommentWatcher(rootRef, layoutListener, scrollListener)
        update()
    }

    private fun updateEntryVisibility(activity: Activity, root: View, entry: View) {
        val commentShown = COMMENT_CONTAINER_IDS.any { name ->
            val id = root.resources.getIdentifier(name, "id", activity.packageName)
            id != 0 && isOnScreen(root.findViewById(id))
        }
        entry.visibility = if (commentShown) View.GONE else View.VISIBLE
    }

    /**
     * Whether [view] is actually on screen.
     *
     * `isShown` alone is not enough: the comment page stays attached and visible
     * inside the host ViewPager while the intro tab is selected, so it would hide the
     * entry permanently. The global visible rect is empty for an off-screen pager page
     * or a collapsed bottom sheet.
     */
    private fun isOnScreen(view: View?): Boolean {
        if (view == null || !view.isShown) return false
        val rect = Rect()
        return view.getGlobalVisibleRect(rect) && !rect.isEmpty
    }

    private fun removeCommentWatcher(activity: Activity) {
        val watcher = commentWatchers.remove(activity) ?: return
        val root = watcher.root.get() ?: return
        runCatching {
            val observer = root.viewTreeObserver
            if (!observer.isAlive) return@runCatching
            observer.removeOnGlobalLayoutListener(watcher.layoutListener)
            observer.removeOnScrollChangedListener(watcher.scrollListener)
        }
    }

    private class CommentWatcher(
        val root: WeakReference<View>,
        val layoutListener: ViewTreeObserver.OnGlobalLayoutListener,
        val scrollListener: ViewTreeObserver.OnScrollChangedListener,
    )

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
        private const val PLAYER_SEEK_WIDGET = "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3"
        private val COMMENT_CONTAINER_IDS = listOf("comment_container", "comment_bottom_sheet")
        private const val MAX_INSTALL_ATTEMPTS = 40
        private const val INSTALL_RETRY_MS = 150L
    }
}
