package im.majo.mikufans.feats.hook

import android.app.Activity
import android.app.Application
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.SkipVideoAdMode
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.BilibiliSponsorBlock
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.allMethods
import im.majo.mikufans.feats.callMethod
import im.majo.mikufans.feats.from
import im.majo.mikufans.feats.hookAfter
import im.majo.mikufans.feats.hookBefore
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class SkipVideoAdHook(env: RoamingEnv) : BaseRoamingHook(env) {
    @Volatile private var lastSeekTime = 0L
    @Volatile private var duration = -1L
    @Volatile private var bvid = ""
    @Volatile private var cid = ""
    @Volatile private var playbackKey = ""
    private val autoSkippedSegments = ConcurrentHashMap.newKeySet<String>()
    private val manualNotifiedSegments = ConcurrentHashMap.newKeySet<String>()
    private val pendingAutoLikeVideos = ConcurrentHashMap.newKeySet<String>()

    private var waitTime = CHECK_INTERVAL_MS
    private var lastObservedPosition: Long? = null
    private var playerCoreServiceRef: WeakReference<Any>? = null
    private var cardPlayerContextRef: WeakReference<Any>? = null
    private var internationalPlayer: SkipVideoAdInternational3204? = null
    private val reflectionFailureLogs = ConcurrentHashMap.newKeySet<String>()
    private val discoveredControllerClasses = ConcurrentHashMap.newKeySet<String>()
    private val playerCoreService: Any?
        get() = playerCoreServiceRef?.get()
    private val cardPlayerContext: Any?
        get() = cardPlayerContextRef?.get()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    override fun startHook() {
        val config = ModuleSettings.refreshSkipVideoAdCache(prefs)
        if (!config.enabled) return disabled()
        SkipVideoAdAutoLike.install(env)
        ensureActivityTracking()
        val count = if (isInternational3204()) {
            installHookGroup("international player") { hookInternationalPlayer() }
        } else {
            observeBoundControllers()
            installHookGroup("playView") { hookPlayViewUnite() } +
                installHookGroup("playerCore") { hookPlayerCoreService() } +
                installHookGroup("cardPlayer") { hookCardPlayerContext() }
        }
        log("startHook: SkipVideoAd, methods=$count")
        if (count == 0 && env.processName == env.packageName) {
            toast("跳过视频广告未找到播放器接口")
        }
    }

    private fun installHookGroup(label: String, block: () -> Int): Int =
        runCatching(block).getOrElse {
            log("SkipVideoAd $label hook group failed", it)
            0
        }

    @Suppress("DEPRECATION")
    private fun isInternational3204(): Boolean {
        if (env.packageName != INTERNATIONAL_PACKAGE || env.processName != INTERNATIONAL_PACKAGE) return false
        val info = runCatching { env.hostContext.packageManager.getPackageInfo(INTERNATIONAL_PACKAGE, 0) }.getOrNull()
            ?: return false
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        return info.versionName == "3.20.4" && code == 8_230_800L
    }

    private fun hookInternationalPlayer(): Int {
        val player = SkipVideoAdInternational3204.resolve(classLoader)
        if (player == null) {
            log("SkipVideoAd 3.20.4 player signatures unavailable")
            return 0
        }
        internationalPlayer = player
        env.hookAfter(player.progressMethod) { param ->
            runCatching {
                val view = param.thisObject as? View ?: return@runCatching
                if (!view.isAttachedToWindow) return@runCatching
                val config = ModuleSettings.refreshSkipVideoAdCache(prefs)
                if (!config.enabled) return@runCatching
                val position = (param.args.getOrNull(0) as? Int)?.toLong() ?: return@runCatching
                val nextDuration = (param.args.getOrNull(1) as? Int)?.toLong() ?: return@runCatching
                if (position < 0 || nextDuration <= 0 || position > nextDuration) return@runCatching
                val snapshot = player.snapshot(view) ?: return@runCatching
                val identity = snapshot.identity
                updateVideoIdentity(identity.bvid, identity.cid)
                val key = identity.key
                SkipVideoAdState.bindView(view, key)
                SkipVideoAdState.bindController(snapshot.controller, key)
                duration = nextDuration
                SkipVideoAdState.updateDuration(key, nextDuration)
                fetchSegmentsIfNeeded()
                checkPosition(position, key, snapshot.controller, view)
            }.onFailure { log("SkipVideoAd 3.20.4 progress callback failed", it) }
        }
        log("SkipVideoAd 3.20.4 player progress hook installed")
        return 1
    }

    private fun checkPosition(position: Long, key: String, controller: Any, view: View? = null) {
        val now = System.currentTimeMillis()
        if (now - lastSeekTime <= waitTime) return
        lastSeekTime = now
        if (replayedFromStart(lastObservedPosition, position)) {
            autoSkippedSegments.clear()
            manualNotifiedSegments.clear()
        }
        lastObservedPosition = position
        waitTime = if (seekTo(position, key, controller, view)) SKIP_COOLDOWN_MS else CHECK_INTERVAL_MS
    }

    private fun observeBoundControllers() {
        SkipVideoAdState.observeControllers { controller ->
            runCatching {
                hookDiscoveredController(controller)
            }.onFailure {
                log("SkipVideoAd discovered controller hook failed at ${controller.javaClass.name}", it)
            }
        }
    }

    private fun hookDiscoveredController(controller: Any) {
        val type = controller.javaClass
        if (!discoveredControllerClasses.add(type.name)) return

        val count = hookCurrentPosition(type, DYNAMIC_STATE_METHOD_NAMES) +
            hookPlayerState(type, DYNAMIC_STATE_METHOD_NAMES)
        if (count > 0) {
            log("SkipVideoAd hooked discovered controller ${type.name}, methods=$count")
        }
    }

    private fun ensureActivityTracking() {
        val application = env.hostContext as? Application ?: return
        if (!callbacksRegistered.compareAndSet(false, true)) return
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) {
                    topActivity = WeakReference(activity)
                }

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) {
                    if (topActivity?.get() === activity) {
                        topActivity = null
                    }
                }
            },
        )
    }

    private fun hookPlayViewUnite(): Int {
        val types = linkedSetOf<Class<*>>()
        PLAYER_MOSS_CANDIDATES.mapNotNullTo(types) { it.from(classLoader) }

        var count = 0
        types.forEach { type ->
            type.safeAllMethods("play view hook")
                .filter { method ->
                    method.name in PLAY_VIEW_METHOD_NAMES &&
                        method.parameterCount >= 1 &&
                        method.parameterTypes.firstOrNull()?.isPlayViewRequestType() == true
                }
                .distinctBy(Method::toGenericString)
                .forEach { method ->
                    count += runCatching {
                        env.hookBefore(method) { param ->
                            runCatching {
                                updateVideoIdentityFromRequest(param.args.firstOrNull())
                                if (method.name != "playViewUnite") return@runCatching
                                val handler = param.args.getOrNull(1) ?: return@runCatching
                                val wrapped = wrapResponseHandlerIfNeeded(handler)
                                if (wrapped !== handler) {
                                    param.args[1] = wrapped
                                }
                            }.onFailure {
                                log("SkipVideoAd play view hook failed at ${method.declaringClass.name}.${method.name}", it)
                            }
                        }
                        1
                    }.getOrElse {
                        log("SkipVideoAd failed to hook ${method.declaringClass.name}.${method.name}", it)
                        0
                    }
                }
        }
        return count
    }

    private fun Class<*>.isPlayViewRequestType(): Boolean {
        val methods = safeAllMethods("play view request")
        return methods.any { it.name == "getBvid" && it.parameterCount == 0 } &&
            methods.any { it.name == "getVod" && it.parameterCount == 0 }
    }

    private fun wrapResponseHandlerIfNeeded(handler: Any): Any {
        val handlerClass = handler.javaClass.interfaces.firstOrNull { type ->
            type.safeAllMethods("play view response").any { it.name == "onNext" && it.parameterCount == 1 }
        } ?: return handler
        return Proxy.newProxyInstance(
            handler.javaClass.classLoader ?: classLoader,
            collectProxyInterfaces(handler, handlerClass),
        ) { _, method, args ->
            runCatching {
                if (method.name == "onNext") {
                    updateVideoIdentityFromReply(args?.firstOrNull())
                }
            }.onFailure {
                log("SkipVideoAd response proxy failed at ${method.declaringClass.name}.${method.name}", it)
            }

            if (args == null) {
                method.invoke(handler)
            } else {
                method.invoke(handler, *args)
            }
        }
    }

    private fun updateVideoIdentityFromRequest(req: Any?) {
        if (!isEnabled() || req == null) return
        var nextBvid = req.callMethod("getBvid") as? String ?: ""
        val vod = req.callMethod("getVod") ?: return
        if (nextBvid.isEmpty()) {
            val aid = vod.callMethod("getAid").asLong() ?: return
            if (aid == -1L) return
            nextBvid = SkipVideoAdState.bvidFromAid(aid)
        }
        val nextCid = vod.callMethod("getCid").asLong()?.toString() ?: return
        updateVideoIdentity(nextBvid, nextCid)
    }

    private fun updateVideoIdentityFromReply(reply: Any?) {
        if (!isEnabled()) return
        val playArc = reply?.callMethod("getPlayArc") ?: return
        val aid = playArc.callMethod("getAid").asLong() ?: return
        if (aid == -1L) return
        val nextCid = playArc.callMethod("getCid").asLong()?.toString() ?: return
        updateVideoIdentity(SkipVideoAdState.bvidFromAid(aid), nextCid)
    }

    private fun updateVideoIdentity(nextBvid: String, nextCid: String) {
        val identity = SkipVideoAdState.resolveVideoIdentity(nextBvid, nextCid) ?: return
        if (identity.bvid == bvid && identity.cid == cid) return

        bvid = identity.bvid
        cid = identity.cid
        playbackKey = identity.key
        duration = -1L
        SkipVideoAdState.activateVideo(identity)
        playerCoreService?.let { SkipVideoAdState.bindController(it, identity.key) }
        cardPlayerContext?.let { SkipVideoAdState.bindController(it, identity.key) }
        autoSkippedSegments.clear()
        manualNotifiedSegments.clear()
        lastSeekTime = 0L
        lastObservedPosition = null
        waitTime = CHECK_INTERVAL_MS
        fetchSegmentsIfNeeded()
    }

    private fun hookPlayerCoreService(): Int {
        var count = 0
        findPlayerCoreServiceClasses().forEach { type ->
            count += hookCurrentPosition(type, STATE_METHOD_NAMES)
            count += hookPlayerState(type, STATE_METHOD_NAMES)
        }
        return count
    }

    private fun hookCardPlayerContext(): Int {
        var count = 0
        findCardPlayerContextClasses().forEach { type ->
            count += hookCurrentPosition(type, CARD_STATE_METHOD_NAMES)
            count += hookPlayerState(type, CARD_STATE_METHOD_NAMES)
        }
        return count
    }

    private fun hookCurrentPosition(type: Class<*>, stateMethodNames: Set<String>): Int {
        val methods = type.safeAllMethods("current position hook")
            .filter {
                it.name == "getCurrentPosition" &&
                    it.parameterCount == 0 &&
                    it.returnType.isNumericType()
            }
            .distinctBy(Method::toGenericString)
            .toList()

        var count = 0
        methods.forEach { method ->
            runCatching {
                env.hookAfter(method) { param ->
                    runCatching {
                        if (!isEnabled()) return@runCatching
                        val controller = param.thisObject ?: return@runCatching
                        val key = rememberPlayerController(controller, stateMethodNames)
                        if (duration <= 0) {
                            duration = resolveDuration(controller)
                            if (duration > 0) {
                                SkipVideoAdState.updateDuration(key, duration)
                            }
                        }
                        fetchSegmentsIfNeeded()
                        val position = param.result.asLong() ?: return@runCatching
                        val state = resolveState(controller, stateMethodNames)
                        if (state in RESET_PLAYER_STATES) {
                            resetPlaybackState(fetchImmediately = false)
                            return@runCatching
                        }
                        checkPosition(position, key, controller)
                    }.onFailure {
                        log("SkipVideoAd currentPosition callback failed at ${method.declaringClass.name}.${method.name}", it)
                    }
                }
                count++
            }.onFailure {
                log("SkipVideoAd failed to hook ${method.declaringClass.name}.${method.name}", it)
            }
        }
        return count
    }

    private fun hookPlayerState(type: Class<*>, stateMethodNames: Set<String>): Int {
        val methods = type.safeAllMethods("player state hook")
            .filter {
                it.name in stateMethodNames &&
                    it.parameterCount == 0 &&
                    it.returnType.isNumericType()
            }
            .distinctBy(Method::toGenericString)
            .toList()

        var count = 0
        methods.forEach { method ->
            runCatching {
                env.hookAfter(method) { param ->
                    runCatching {
                        if (!isEnabled()) return@runCatching
                        val controller = param.thisObject ?: return@runCatching
                        val key = rememberPlayerController(controller, stateMethodNames)
                        val state = param.result.asInt() ?: return@runCatching
                        if (state in 3..5 && duration <= 0) {
                            duration = resolveDuration(controller)
                            if (duration > 0) {
                                SkipVideoAdState.updateDuration(key, duration)
                            }
                        }
                        if (state in RESET_PLAYER_STATES) {
                            resetPlaybackState(fetchImmediately = true)
                        }
                    }.onFailure {
                        log("SkipVideoAd playerState callback failed at ${method.declaringClass.name}.${method.name}", it)
                    }
                }
                count++
            }.onFailure {
                log("SkipVideoAd failed to hook ${method.declaringClass.name}.${method.name}", it)
            }
        }
        return count
    }

    private fun resolveDuration(controller: Any): Long {
        return controller.callMethod("getDuration").asLong()
            ?: controller.callMethod("getRealDuration").asLong()
            ?: -1L
    }

    private fun rememberPlayerController(controller: Any, stateMethodNames: Set<String>): String {
        if (controller.javaClass.name.contains("bilicardplayer") || stateMethodNames == CARD_STATE_METHOD_NAMES) {
            cardPlayerContextRef = WeakReference(controller)
        } else {
            playerCoreServiceRef = WeakReference(controller)
        }
        val key = SkipVideoAdState.keyForController(controller) ?: videoKey()
        updatePlaybackKey(key)
        SkipVideoAdState.bindController(controller, key)
        return key
    }

    private fun updatePlaybackKey(key: String) {
        if (key.isBlank() || key == playbackKey) return
        playbackKey = key
        duration = -1L
        autoSkippedSegments.clear()
        manualNotifiedSegments.clear()
        lastObservedPosition = null
        waitTime = CHECK_INTERVAL_MS
    }

    private fun resolveState(controller: Any, methodNames: Set<String>): Int? {
        methodNames.forEach { name ->
            controller.callMethod(name).asInt()?.let { return it }
        }
        return null
    }

    private fun resetPlaybackState(fetchImmediately: Boolean) {
        duration = -1L
        autoSkippedSegments.clear()
        manualNotifiedSegments.clear()
        lastObservedPosition = null
        playerCoreServiceRef = null
        cardPlayerContextRef = null
        if (fetchImmediately) {
            fetchSegmentsIfNeeded()
        }
    }

    private fun findPlayerCoreServiceClasses(): List<Class<*>> {
        val candidates = linkedSetOf<Class<*>>()
        PLAYER_CORE_SERVICE_INTERFACE.from(classLoader)?.let(candidates::add)
        PLAYER_CORE_SERVICE_CANDIDATES.mapNotNullTo(candidates) { it.from(classLoader) }
        return candidates.distinctBy { it.name }
    }

    private fun findCardPlayerContextClasses(): List<Class<*>> {
        val candidates = linkedSetOf<Class<*>>()
        CARD_PLAYER_CONTEXT_INTERFACE.from(classLoader)?.let(candidates::add)
        CARD_PLAYER_CONTEXT_CANDIDATES.mapNotNullTo(candidates) { it.from(classLoader) }
        return candidates.distinctBy { it.name }
    }

    private fun fetchSegmentsIfNeeded() {
        val config = ModuleSettings.refreshSkipVideoAdCache(prefs)
        if (!config.enabled) return
        val currentBvid = bvid
        val currentCid = cid
        if (currentBvid.isBlank() || currentCid.isBlank()) return

        val identity = SkipVideoAdState.resolveVideoIdentity(currentBvid, currentCid) ?: return
        SkipVideoAdState.requestSegmentsIfMissing(
            identity,
            config.enabledCategories,
            allowHistorical = internationalPlayer != null,
            requestAllowed = {
                ModuleSettings.refreshSkipVideoAdCache(prefs).enabled && videoKey() == identity.key
            },
        ) { message, throwable ->
            log(message, throwable)
        }
    }

    private fun videoKey(): String =
        SkipVideoAdState.resolveVideoIdentity(bvid, cid)?.key ?: ""

    private fun seekTo(position: Long, key: String, controller: Any, view: View?): Boolean {
        val config = ModuleSettings.getSkipVideoAdCache(prefs)
        if (!config.enabled || key != videoKey()) return false
        val state = timelineStateFor(key)
        val videoDuration = state?.durationMs?.takeIf { it > 0L } ?: duration
        if (videoDuration <= 0 || position < 0 || position > videoDuration) return false

        state?.segments.orEmpty().forEach { segment ->
            val mode = effectiveSkipMode(segment.source, config.modes[segment.category] ?: SkipVideoAdMode.IGNORE)
            if (mode == SkipVideoAdMode.IGNORE) return@forEach
            val start = (segment.segment[0] * 1000).toLong()
            val end = (segment.segment[1] * 1000).toLong()
            if (start < 0 || start >= videoDuration || end > videoDuration + DURATION_TOLERANCE_MS) return@forEach
            val segmentKey = playbackSegmentKey(state?.key ?: key, segment)
            if (position < start - AUTO_SKIP_REARM_THRESHOLD_MS) {
                autoSkippedSegments.remove("$segmentKey:auto")
                manualNotifiedSegments.remove("$segmentKey:manual")
                return@forEach
            }
            if (position >= start - PRE_SKIP_THRESHOLD_MS && position < end) {
                val seekTarget = skipTargetAfter(end, videoDuration)
                when (mode) {
                    SkipVideoAdMode.AUTO_SKIP -> {
                        val autoKey = "$segmentKey:auto"
                        if (!autoSkippedSegments.add(autoKey)) return@forEach
                        if (seekPlayerTo(seekTarget, segment, controller)) {
                            requestAutoLikeAfterSkip(key)
                            return true
                        }
                        autoSkippedSegments.remove(autoKey)
                    }
                    SkipVideoAdMode.MANUAL_SKIP -> {
                        val manualKey = "$segmentKey:manual"
                        if (manualNotifiedSegments.add(manualKey)) {
                            showManualSkipPrompt(seekTarget, segment, controller, key, view)
                        }
                    }
                    SkipVideoAdMode.SHOW_IN_BAR,
                    SkipVideoAdMode.IGNORE -> Unit
                }
            }
        }
        return false
    }

    private fun playbackSegmentKey(key: String, segment: BilibiliSponsorBlock.Segment): String =
        key + ":" + segmentStateKey(segment)

    private fun skipTargetAfter(end: Long, videoDuration: Long): Long {
        val target = end + POST_SKIP_PADDING_MS
        return if (videoDuration > 0) target.coerceAtMost(videoDuration) else target
    }

    private fun timelineStateFor(key: String): SkipVideoAdState.TimelineMarkerState? =
        SkipVideoAdState.stateForKey(key)

    private fun seekPlayerTo(
        position: Long,
        segment: BilibiliSponsorBlock.Segment,
        preferredController: Any? = null,
    ): Boolean {
        val controllers = buildList {
            preferredController?.let(::add)
            if (internationalPlayer == null) {
                cardPlayerContext?.let(::add)
                playerCoreService?.let(::add)
            }
        }.distinctBy { System.identityHashCode(it) }
        if (controllers.isEmpty()) return false

        controllers.forEach { controller ->
            val skipped = internationalPlayer?.seek(controller, position) ?: invokeSeek(controller, position)
            if (skipped) {
                log("SkipVideoAd skipped ${segment.category} to $position via ${controller.javaClass.name}")
                toast(skipToastMessage(segment))
                return true
            }
        }
        return false
    }

    private fun invokeSeek(controller: Any, position: Long): Boolean {
        val method = controller.javaClass.safeAllMethods("seek target")
            .firstOrNull { it.isSeekToMethod() }
            ?: return false
        val args = when (method.parameterCount) {
            1 -> arrayOf(position.coerceToMethodType(method.parameterTypes[0]))
            2 -> arrayOf(position.coerceToMethodType(method.parameterTypes[0]), true)
            else -> return false
        }
        return runCatching {
            method.invoke(controller, *args)
            true
        }.onFailure {
            log("SkipVideoAd seekTo failed via ${controller.javaClass.name}", it)
        }.getOrDefault(false)
    }

    private fun Method.isSeekToMethod(): Boolean {
        if (name != "seekTo" || parameterCount !in 1..2) return false
        if (!parameterTypes[0].isNumericType()) return false
        return parameterCount == 1 || parameterTypes[1].isBooleanType()
    }

    private fun Class<*>.isNumericType(): Boolean =
        this == Int::class.javaPrimitiveType ||
            this == Int::class.javaObjectType ||
            this == Long::class.javaPrimitiveType ||
            this == Long::class.javaObjectType

    private fun Class<*>.isBooleanType(): Boolean =
        this == Boolean::class.javaPrimitiveType || this == Boolean::class.javaObjectType

    private fun Class<*>.safeAllMethods(reason: String): List<Method> =
        runCatching { allMethods().toList() }
            .getOrElse {
                logReflectionFailure(reason, name, it)
                emptyList()
            }

    private fun logReflectionFailure(reason: String, typeName: String, throwable: Throwable) {
        if (reflectionFailureLogs.add("$reason#$typeName")) {
            log("SkipVideoAd failed to inspect $typeName for $reason", throwable)
        }
    }

    private fun toast(message: String) {
        mainHandler.post {
            Toast.makeText(env.hostContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showManualSkipPrompt(
        position: Long,
        segment: BilibiliSponsorBlock.Segment,
        controller: Any?,
        key: String,
        view: View?,
    ) {
        val activity = topActivity?.get()
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            toast(manualSkipToastMessage(segment))
            return
        }

        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed ||
                !manualPromptIsCurrent(segment, controller, key, view)
            ) return@runOnUiThread

            val root = activity.findViewById<ViewGroup>(android.R.id.content)
                ?: activity.window?.decorView as? ViewGroup
                ?: return@runOnUiThread
            root.findViewWithTag<View>(MANUAL_PROMPT_TAG)?.let(root::removeView)

            val prompt = LinearLayout(activity).apply {
                tag = MANUAL_PROMPT_TAG
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                elevation = dp(12).toFloat()
                setPadding(dp(12), dp(8), dp(8), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(22).toFloat()
                    setColor(MANUAL_PROMPT_BACKGROUND)
                }
                setOnClickListener {
                    removeFromParent(this)
                    skipFromManualPrompt(position, segment, controller, key, view)
                }
            }

            val textColumn = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    TextView(activity).apply {
                        text = manualPromptTitle(segment)
                        textSize = 13f
                        maxWidth = dp(190)
                        maxLines = 2
                        setTextColor(Color.WHITE)
                    },
                )
                addView(
                    TextView(activity).apply {
                        text = manualPromptTimeRange(segment)
                        textSize = 11f
                        maxWidth = dp(190)
                        maxLines = 2
                        setTextColor(MANUAL_PROMPT_SECONDARY_TEXT)
                    },
                )
            }

            val actionView = TextView(activity).apply {
                text = "跳过"
                contentDescription = if (segment.source == BilibiliSponsorBlock.SegmentSource.HISTORICAL_UNVERIFIED) {
                    "跳过历史${categoryLabel(segment)}片段，原分 P 身份未核验"
                } else {
                    "跳过${categoryLabel(segment)}片段"
                }
                textSize = 13f
                gravity = Gravity.CENTER
                minWidth = dp(54)
                minHeight = dp(48)
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(MANUAL_PROMPT_ACTION_BACKGROUND)
                }
                setOnClickListener {
                    removeFromParent(prompt)
                    skipFromManualPrompt(position, segment, controller, key, view)
                }
            }

            prompt.addView(
                textColumn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(12)
                },
            )
            prompt.addView(actionView)

            val videoAreaId = activity.resources.getIdentifier("video_area", "id", env.packageName)
            val videoArea = videoAreaId.takeIf { it != 0 }?.let { root.findViewById<View>(it) }
                ?.takeIf { it.isAttachedToWindow && it.height > 0 }
            val anchor = videoArea ?: view?.takeIf { it.isAttachedToWindow && it.height > 0 }
            val params = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                (if (anchor != null) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL,
            ).apply {
                if (anchor != null) {
                    val playerLocation = IntArray(2)
                    val rootLocation = IntArray(2)
                    anchor.getLocationInWindow(playerLocation)
                    root.getLocationInWindow(rootLocation)
                    val anchorBottom = if (anchor === videoArea) anchor.height else 0
                    topMargin = (playerLocation[1] + anchorBottom - rootLocation[1] - dp(112))
                        .coerceIn(0, maxOf(0, root.height - dp(64)))
                } else {
                    bottomMargin = dp(manualPromptBottomMarginDp(controller))
                }
                marginStart = dp(16)
                marginEnd = dp(16)
            }
            root.addView(prompt, params)
            mainHandler.postDelayed({
                removeFromParent(prompt)
            }, MANUAL_PROMPT_DURATION_MS)
        }
    }

    private fun skipFromManualPrompt(
        position: Long,
        segment: BilibiliSponsorBlock.Segment,
        controller: Any?,
        key: String,
        view: View?,
    ) {
        if (!manualPromptIsCurrent(segment, controller, key, view)) return
        if (seekPlayerTo(position, segment, controller)) {
            requestAutoLikeAfterSkip(key)
        }
    }

    private fun manualPromptIsCurrent(
        segment: BilibiliSponsorBlock.Segment,
        controller: Any?,
        key: String,
        view: View?,
    ): Boolean {
        val config = ModuleSettings.refreshSkipVideoAdCache(prefs)
        if (!config.enabled || key != videoKey() || controller == null) return false
        val mode = config.modes[segment.category] ?: SkipVideoAdMode.IGNORE
        if (effectiveSkipMode(segment.source, mode) != SkipVideoAdMode.MANUAL_SKIP) return false
        val current = timelineStateFor(key)?.segments?.any {
            it.source == segment.source && it.uuid == segment.uuid && it.category == segment.category &&
                it.segment.contentEquals(segment.segment)
        } ?: false
        if (!current) return false
        val player = internationalPlayer
        if (player != null) {
            val snapshot = view?.let(player::snapshot) ?: return false
            if (snapshot.identity.key != key || snapshot.controller !== controller) return false
            val currentPosition = player.currentPosition(controller) ?: return false
            val start = (segment.segment[0] * 1000).toLong()
            val end = (segment.segment[1] * 1000).toLong()
            if (currentPosition < start - PRE_SKIP_THRESHOLD_MS || currentPosition >= end) return false
        }
        return true
    }

    private fun requestAutoLikeAfterSkip(key: String) {
        if (!ModuleSettings.getSkipVideoAdCache(prefs).autoLikeEnabled) return
        val videoLikeKey = autoLikeKey(key) ?: return
        if (!pendingAutoLikeVideos.add(videoLikeKey)) return

        mainHandler.postDelayed({
            attemptAutoLike(videoLikeKey, 1)
        }, AUTO_LIKE_DELAY_MS)
    }

    private fun attemptAutoLike(videoLikeKey: String, attempt: Int) {
        if (!ModuleSettings.refreshSkipVideoAdCache(prefs).autoLikeEnabled || videoLikeKey != videoKey()) {
            pendingAutoLikeVideos.remove(videoLikeKey)
            return
        }

        when (SkipVideoAdAutoLike.likeCurrentVideo(::log)) {
            SkipVideoAdAutoLike.AutoLikeResult.PERFORMED -> {
                log("SkipVideoAd auto-liked current video")
                pendingAutoLikeVideos.remove(videoLikeKey)
            }
            SkipVideoAdAutoLike.AutoLikeResult.ALREADY_LIKED -> {
                pendingAutoLikeVideos.remove(videoLikeKey)
            }
            SkipVideoAdAutoLike.AutoLikeResult.NO_CANDIDATE -> {
                if (attempt >= AUTO_LIKE_MAX_ATTEMPTS) {
                    log("SkipVideoAd auto-like found no ready like action")
                    pendingAutoLikeVideos.remove(videoLikeKey)
                } else {
                    mainHandler.postDelayed({
                        attemptAutoLike(videoLikeKey, attempt + 1)
                    }, AUTO_LIKE_RETRY_DELAY_MS)
                }
            }
        }
    }

    private fun autoLikeKey(key: String): String? =
        key.ifBlank { videoKey() }
            .ifBlank {
                listOf(bvid, cid)
                    .filter { it.isNotBlank() }
                    .joinToString(":")
            }
            .ifBlank { null }

    private fun removeFromParent(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private fun dp(value: Int): Int =
        (value * env.hostContext.resources.displayMetrics.density + 0.5f).toInt()

    private fun manualPromptBottomMarginDp(controller: Any?): Int {
        val controllerName = controller?.javaClass?.name.orEmpty()
        return if (".video.story." in controllerName) {
            STORY_MANUAL_PROMPT_BOTTOM_MARGIN_DP
        } else {
            MANUAL_PROMPT_BOTTOM_MARGIN_DP
        }
    }

    private fun isEnabled(): Boolean =
        ModuleSettings.isSkipVideoAdEnabledCached(prefs)

    private fun Any?.asInt(): Int? = when (this) {
        is Number -> toInt()
        is String -> toIntOrNull()
        else -> null
    }

    private fun Any?.asLong(): Long? = when (this) {
        is Number -> toLong()
        is String -> toLongOrNull()
        else -> null
    }

    private fun Long.coerceToMethodType(type: Class<*>): Any =
        when (type) {
            Int::class.javaPrimitiveType,
            Int::class.javaObjectType,
            Short::class.javaPrimitiveType,
            Short::class.javaObjectType -> toInt()
            else -> this
        }

    private fun collectProxyInterfaces(original: Any, primaryType: Class<*>): Array<Class<*>> =
        buildSet {
            add(primaryType)
            original.javaClass.interfaces.forEach(::add)
            original.javaClass.takeIf { it.isInterface }?.let(::add)
        }.toTypedArray()

    private fun skipToastMessage(segment: BilibiliSponsorBlock.Segment): String =
        "已跳过${categoryLabel(segment)}"

    private fun manualSkipToastMessage(segment: BilibiliSponsorBlock.Segment): String =
        if (segment.source == BilibiliSponsorBlock.SegmentSource.HISTORICAL_UNVERIFIED) {
            "历史${categoryLabel(segment)}片段：原分 P 身份未核验"
        } else {
            "检测到${categoryLabel(segment)}片段"
        }

    private fun manualPromptTitle(segment: BilibiliSponsorBlock.Segment): String =
        if (segment.source == BilibiliSponsorBlock.SegmentSource.HISTORICAL_UNVERIFIED) {
            "历史片段 · ${categoryLabel(segment)}"
        } else {
            "检测到${categoryLabel(segment)}片段"
        }

    private fun manualPromptTimeRange(segment: BilibiliSponsorBlock.Segment): String =
        (if (segment.source == BilibiliSponsorBlock.SegmentSource.HISTORICAL_UNVERIFIED) {
            "原分 P 身份未核验\n"
        } else "") + "${formatSeconds(segment.segment[0])} - ${formatSeconds(segment.segment[1])}"

    private fun categoryLabel(segment: BilibiliSponsorBlock.Segment): String =
        ModuleSettings.skipVideoAdCategories
            .firstOrNull { it.key == segment.category }
            ?.label
            ?: segment.category

    private fun segmentStateKey(segment: BilibiliSponsorBlock.Segment): String {
        val uuid = segment.uuid.trim()
        if (uuid.isNotEmpty()) return "${segment.source}:$uuid"
        return buildString {
            append(segment.source)
            append(':')
            append(segment.category)
            append(':')
            append(segment.segment[0])
            append(':')
            append(segment.segment[1])
        }
    }

    private fun formatSeconds(value: Float): String = String.format(Locale.US, "%.1fs", value)

    private companion object {
        private const val INTERNATIONAL_PACKAGE = "com.bilibili.app.in"
        private const val PLAYER_CORE_SERVICE_INTERFACE = "tv.danmaku.biliplayerv2.service.IPlayerCoreService"
        private const val CARD_PLAYER_CONTEXT_INTERFACE = "tv.danmaku.video.bilicardplayer.ICardPlayerContext"
        private const val CHECK_INTERVAL_MS = 250L
        private const val PRE_SKIP_THRESHOLD_MS = 300L
        private const val POST_SKIP_PADDING_MS = 500L
        private const val DURATION_TOLERANCE_MS = 1000L
        private const val AUTO_SKIP_REARM_THRESHOLD_MS = 1200L
        private const val SKIP_COOLDOWN_MS = 1000L
        private const val MANUAL_PROMPT_DURATION_MS = 7000L
        private const val AUTO_LIKE_DELAY_MS = 400L
        private const val AUTO_LIKE_RETRY_DELAY_MS = 350L
        private const val AUTO_LIKE_MAX_ATTEMPTS = 5
        private const val MANUAL_PROMPT_BOTTOM_MARGIN_DP = 92
        private const val STORY_MANUAL_PROMPT_BOTTOM_MARGIN_DP = 216
        private const val MANUAL_PROMPT_TAG = "bbzq_skip_video_ad_manual_prompt"
        private val PLAY_VIEW_METHOD_NAMES = setOf("executePlayViewUnite", "playViewUnite")
        private val STATE_METHOD_NAMES = setOf("getState")
        private val CARD_STATE_METHOD_NAMES = setOf("getPlayerState", "getState")
        private val DYNAMIC_STATE_METHOD_NAMES = setOf("getState", "getPlayerState")
        private val RESET_PLAYER_STATES = setOf(2)
        private val MANUAL_PROMPT_BACKGROUND = Color.argb(230, 18, 18, 18)
        private val MANUAL_PROMPT_ACTION_BACKGROUND = Color.rgb(251, 114, 153)
        private val MANUAL_PROMPT_SECONDARY_TEXT = Color.argb(190, 255, 255, 255)

        private val PLAYER_CORE_SERVICE_CANDIDATES = arrayOf(
            "tv.danmaku.biliplayerv2.service.PlayerCoreService",
            "tv.danmaku.biliplayerimpl.core.PlayerCoreService",
            "com.bilibili.playerbizcommon.service.PlayerCoreService",
        )
        private val CARD_PLAYER_CONTEXT_CANDIDATES = arrayOf(
            "tv.danmaku.video.bilicardplayer.CardPlayerContext",
        )
        private val PLAYER_MOSS_CANDIDATES = arrayOf(
            "com.bapis.bilibili.app.playerunite.v1.PlayerMoss",
            "com.bapis.bilibili.p4218app.playerunite.p4240v1.PlayerMoss",
            "com.bapis.bilibili.p4218app.playerunite.p4240v1.KPlayerMoss",
        )

        private val callbacksRegistered = java.util.concurrent.atomic.AtomicBoolean(false)

        @Volatile
        private var topActivity: WeakReference<Activity>? = null
    }
}

internal fun replayedFromStart(previousPosition: Long?, currentPosition: Long): Boolean =
    previousPosition != null && currentPosition in 0..1000 && previousPosition - currentPosition > 1200
