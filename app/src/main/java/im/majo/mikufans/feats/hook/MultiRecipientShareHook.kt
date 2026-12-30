package im.majo.mikufans.feats.hook

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.callMethod
import im.majo.mikufans.feats.export.ui.dp
import im.majo.mikufans.feats.export.ui.hostDialog
import im.majo.mikufans.feats.export.ui.isActivityAlive
import im.majo.mikufans.feats.from
import im.majo.mikufans.feats.getObjectField
import im.majo.mikufans.feats.hookAfterMethod
import im.majo.mikufans.feats.hookBeforeMethod
import im.majo.mikufans.feats.methodOrNull
import im.majo.mikufans.feats.setObjectField
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.WeakHashMap

/**
 * Adds an independent multi-select entry beside the IM share title.
 *
 * The host picker stays single-select and its own presenter is never called
 * or intercepted. Each recipient is sent through a separate presenter
 * instance with a private callback proxy; before dispatch the conversation
 * must be a private chat whose receive id is exactly the selected target, and
 * a callback only confirms that same target. Anything else is unknown.
 */
class MultiRecipientShareHook(env: RoamingEnv) : BaseRoamingHook(env) {
    private val states = WeakHashMap<Activity, PickerState>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var presenterClass: Class<*>
    private lateinit var callbackClass: Class<*>
    private lateinit var modelClass: Class<*>
    private lateinit var sendCardMethod: Method
    private lateinit var openMoreMethod: Method
    private var shareSuccessMethod: Method? = null

    override fun startHook() {
        if (!isSupportedHost()) return unsupported()
        val activityClass = ACTIVITY.from(classLoader) ?: return
        val adapterClass = ADAPTER.from(classLoader) ?: return
        val presenter = PRESENTER.from(classLoader) ?: return
        val callback = CALLBACK.from(classLoader) ?: return
        val model = MODEL.from(classLoader) ?: return
        val conversation = CONVERSATION.from(classLoader) ?: return

        val sendCard = presenter.methodOrNull("B", conversation) ?: return
        val openMore = activityClass.methodOrNull("k9") ?: return

        presenterClass = presenter
        callbackClass = callback
        modelClass = model
        sendCardMethod = sendCard
        openMoreMethod = openMore
        // Native success callback: Q0(1, 1, 0) -> p5 -> setResult(1) + finish.
        shareSuccessMethod = activityClass.methodOrNull("Q0", Integer.TYPE, Integer.TYPE, java.lang.Long.TYPE)

        var count = 0
        count += env.hookAfterMethod(activityClass, "initView") { param ->
            injectMoreEntry(param.thisObject as? Activity)
        }
        count += env.hookAfterMethod(activityClass, "onDestroy") { param ->
            cleanup(param.thisObject as? Activity)
        }
        count += env.hookAfterMethod(adapterClass, "A0", List::class.java) { param ->
            refreshForAdapter(param.thisObject)
        }
        count += env.hookBeforeMethod(
            activityClass, "onActivityResult",
            Integer.TYPE, Integer.TYPE, Intent::class.java,
        ) { param ->
            consumeMoreResult(param)
        }
        log("startHook: multi-recipient share, methods=$count")
    }

    private fun isSupportedHost(): Boolean {
        if (env.packageName != HOST || env.processName != env.packageName) return false
        if (!ModuleSettings.isMultiShareEnabled(prefs)) return false
        val info = env.hostContext.packageManager.getPackageInfo(env.packageName, 0)
        val code = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        return info.versionName == "3.20.4" && code == 8_230_800L
    }

    /** Only a single-video share: host type 5 with a video URL or a content id. */
    private fun isVideoShare(activity: Activity): Boolean {
        val presenter = activity.getObjectField("C1") ?: return false
        val model = presenter.callMethod("w") ?: return false
        if (model.callMethod("k") as? Boolean != true) return false
        val contentId = (model.callMethod("e") as? Number)?.toLong() ?: -1L
        val url = (model.getObjectField("e") as? String) ?: (model.getObjectField("i") as? String)
        return contentId > 0 || url?.contains("/video/") == true
    }

    private fun injectMoreEntry(activity: Activity?) {
        if (activity == null || !isVideoShare(activity)) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (content.findViewWithTag<View>(MORE_ENTRY_TAG) != null) return
        val recycler = activity.getObjectField("v0") as? ViewGroup ?: return
        val state = stateFor(activity)
        val entry = createMoreEntry(activity)
        val params: ViewGroup.LayoutParams = if (content is FrameLayout) {
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.TOP or Gravity.START }
        } else {
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        content.addView(entry, params)
        entry.bringToFront()
        state.moreEntry = entry
        state.moreCircle = entry.findViewWithTag<View>(CIRCLE_TAG)
        state.moreIcon = entry.findViewWithTag<ImageView>(ICON_TAG)
        state.moreLabel = entry.findViewWithTag<TextView>(LABEL_TAG)
        state.recycler = recycler
        state.labelId = hostId("f4")
        state.avatarId = hostId("x")
        state.rightReserve = dp(activity, RIGHT_RESERVE_DP)
        // Reserve one item on the right so the "more" item can scroll clear of the entry.
        recycler.clipToPadding = false
        recycler.setPadding(
            recycler.paddingLeft,
            recycler.paddingTop,
            recycler.paddingRight + state.rightReserve,
            recycler.paddingBottom,
        )
        entry.setOnClickListener { openSelection(activity) }

        fun position() = positionMoreEntry(activity, state)
        recycler.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> position() }
        content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> position() }
        entry.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> position() }
        val scrollListener = ViewTreeObserver.OnScrollChangedListener { position() }
        state.scrollListener = scrollListener
        runCatching { recycler.viewTreeObserver.addOnScrollChangedListener(scrollListener) }
        recycler.post { position() }
        // The contact row is filled and animated after initView; recheck until settled.
        repeat(ALIGN_CHECKS) { index ->
            mainHandler.postDelayed({
                if (entry.isAttachedToWindow) position()
            }, ALIGN_INTERVAL_MS * (index + 1))
        }
    }

    private fun hostId(name: String): Int =
        runCatching {
            val type = Class.forName("bv0.f", false, classLoader)
            val field = type.getDeclaredField(name)
            field.isAccessible = true
            field.getInt(null)
        }.getOrDefault(0)

    /**
     * Places the multi-select entry immediately right of the host's "more"
     * item as a content overlay. It follows the RecyclerView while scrolling
     * and hides when that item is not visible or there is no room, so no host
     * item is changed and no other button is covered. The right padding
     * reserves one item, so at the scroll end the entry fits instead of being
     * hidden.
     */
    private fun positionMoreEntry(activity: Activity, state: PickerState) {
        val entry = state.moreEntry ?: return
        val recycler = state.recycler ?: return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val list = activity.getObjectField("x1")?.getObjectField("c") as? List<*>
        val moreIndex = list?.indexOfFirst { (it?.getObjectField("b") as? Int) == MORE_ITEM_TYPE } ?: -1
        if (moreIndex < 0) return hideMoreEntry(entry)
        val moreName = list?.getOrNull(moreIndex)?.getObjectField("d") as? String ?: ""
        val itemView = findMoreItemView(recycler, moreIndex, moreName, state.labelId)
            ?: return hideMoreEntry(entry)
        if (!itemView.isShown) return hideMoreEntry(entry)

        val hostLabel = (if (moreName.isNotBlank()) findText(itemView, moreName) else null)
            ?: state.labelId.takeIf { it != 0 }?.let { itemView.findViewById<TextView>(it) }
        val avatar = state.avatarId.takeIf { it != 0 }?.let { itemView.findViewById<View>(it) }
            ?: findAvatar(itemView)

        val itemLocation = IntArray(2)
        itemView.getLocationInWindow(itemLocation)
        val contentLocation = IntArray(2)
        content.getLocationInWindow(contentLocation)
        val itemRight = itemLocation[0] - contentLocation[0] + itemView.width
        val edge = dp(activity, 2)
        val available = content.width - itemRight - edge
        if (available < dp(activity, 24)) return hideMoreEntry(entry)

        // Stable size: fixed after the first real avatar measurement, never resized by scrolling.
        state.moreCircle?.let { circle ->
            val measured = avatar?.width?.takeIf { it > 0 }
            val size = when {
                state.circleSize > 0 -> state.circleSize
                measured != null -> {
                    val maxCircle = (state.rightReserve - edge).coerceAtLeast(dp(activity, 24))
                    measured.coerceIn(dp(activity, 24), maxCircle).also { state.circleSize = it }
                }
                else -> dp(activity, 40)
            }
            val circleParams = circle.layoutParams
            if (circleParams.width != size || circleParams.height != size) {
                circleParams.width = size
                circleParams.height = size
                circle.layoutParams = circleParams
            }
        }
        val label = state.moreLabel
        if (hostLabel != null && label != null) {
            if (state.labelSize != hostLabel.textSize) {
                state.labelSize = hostLabel.textSize
                label.setTextSize(TypedValue.COMPLEX_UNIT_PX, hostLabel.textSize)
            }
            if (state.labelColor != hostLabel.currentTextColor) {
                state.labelColor = hostLabel.currentTextColor
                label.setTextColor(hostLabel.currentTextColor)
            }
            if (state.labelMaxWidth <= 0) {
                state.labelMaxWidth = (state.rightReserve - edge).coerceAtLeast(dp(activity, 24))
                label.maxWidth = state.labelMaxWidth
            }
        }

        entry.visibility = View.VISIBLE
        // No frame margins: place the overlay only by translation from real window positions.
        val entryLocation = IntArray(2)
        entry.getLocationInWindow(entryLocation)
        val deltaX = itemLocation[0] + itemView.width + edge - entryLocation[0]
        if (deltaX != 0) entry.translationX += deltaX
        val circle = state.moreCircle
        if (circle != null && avatar != null) {
            val circleLocation = IntArray(2)
            circle.getLocationInWindow(circleLocation)
            val avatarLocation = IntArray(2)
            avatar.getLocationInWindow(avatarLocation)
            // Compare centres, not tops: the two views have different heights.
            val deltaY = (avatarLocation[1] + avatar.height / 2) - (circleLocation[1] + circle.height / 2)
            if (deltaY != 0) entry.translationY += deltaY
        }
        if (label != null && hostLabel != null) {
            val labelLocation = IntArray(2)
            label.getLocationInWindow(labelLocation)
            val hostLabelLocation = IntArray(2)
            hostLabel.getLocationInWindow(hostLabelLocation)
            val delta = (hostLabelLocation[1] + hostLabel.baseline) - (labelLocation[1] + label.baseline)
            if (delta != 0) label.translationY += delta
        }
    }

    private fun findText(view: View, text: String): TextView? {
        if (view is TextView && view.text?.toString()?.trim() == text.trim()) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val child = view.getChildAt(index) ?: continue
                findText(child, text)?.let { return it }
            }
        }
        return null
    }

    /** Largest visible square image-like child; the host avatar is a BiliImageView. */
    private fun findAvatar(itemView: View): View? {
        var best: View? = null
        var bestArea = 0
        fun visit(current: View) {
            if (current !is TextView && current.isShown &&
                current.width > 0 && current.width == current.height
            ) {
                val area = current.width * current.height
                if (area > bestArea) {
                    bestArea = area
                    best = current
                }
            }
            if (current is ViewGroup) {
                for (index in 0 until current.childCount) {
                    current.getChildAt(index)?.let(::visit)
                }
            }
        }
        (itemView as? ViewGroup)?.let { group ->
            for (index in 0 until group.childCount) {
                group.getChildAt(index)?.let(::visit)
            }
        }
        return best
    }

    private fun findMoreItemView(
        recycler: ViewGroup,
        moreIndex: Int,
        moreName: String,
        labelId: Int,
    ): View? {
        for (index in 0 until recycler.childCount) {
            val child = recycler.getChildAt(index)
            val position = recycler.callMethod("getChildAdapterPosition", child) as? Int
            if (position == moreIndex) return child
        }
        // Obfuscated hosts may lack the position method; fall back to the label text.
        if (moreName.isNotBlank() && labelId != 0) {
            for (index in 0 until recycler.childCount) {
                val child = recycler.getChildAt(index) ?: continue
                val text = child.findViewById<TextView>(labelId)?.text?.toString()
                if (text == moreName) return child
            }
        }
        return null
    }

    private fun hideMoreEntry(entry: View) {
        if (entry.visibility != View.GONE) entry.visibility = View.GONE
    }

    private fun createMoreEntry(activity: Activity): View {
        val circle = FrameLayout(activity).apply {
            tag = CIRCLE_TAG
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFF1F2F3.toInt())
            }
        }
        circle.addView(
            ImageView(activity).apply {
                tag = ICON_TAG
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setImageDrawable(DoubleCheckDrawable(0xFF61666D.toInt(), dp(activity, 2).toFloat()))
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        return LinearLayout(activity).apply {
            tag = MORE_ENTRY_TAG
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            // Keeps the baseline-shifted label inside the clickable root bounds.
            setPadding(0, 0, 0, dp(activity, 16))
            isClickable = true
            isFocusable = true
            addView(circle, LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 40)))
            addView(
                TextView(activity).apply {
                    tag = LABEL_TAG
                    text = "多选"
                    gravity = Gravity.CENTER
                    setTextColor(0xFF61666D.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
    }

    /** Two round-capped checks at about 40% of the circle with a 2dp stroke. */
    private class DoubleCheckDrawable(
        private val checkColor: Int,
        private val strokeWidth: Float,
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = checkColor
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun draw(canvas: Canvas) {
            val width = bounds.width().toFloat()
            val height = bounds.height().toFloat()
            if (width <= 0f || height <= 0f) return
            paint.strokeWidth = strokeWidth
            val size = minOf(width, height) * 0.4f
            val left = (width - size) / 2f
            val top = (height - size) / 2f
            fun x(value: Float) = left + size * value
            fun y(value: Float) = top + size * value
            val path = Path()
            path.moveTo(x(0.02f), y(0.55f))
            path.lineTo(x(0.26f), y(0.80f))
            path.lineTo(x(0.62f), y(0.30f))
            canvas.drawPath(path, paint)
            path.reset()
            path.moveTo(x(0.34f), y(0.55f))
            path.lineTo(x(0.58f), y(0.80f))
            path.lineTo(x(0.94f), y(0.30f))
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun stateFor(activity: Activity): PickerState =
        states.getOrPut(activity) { PickerState(WeakReference(activity)) }

    private fun cleanup(activity: Activity?) {
        if (activity == null) return
        val state = states.remove(activity) ?: return
        state.selectionDialog?.dismiss()
        state.confirmationDialog?.dismiss()
        state.progressDialog?.dismiss()
        state.resultsDialog?.dismiss()
        state.scrollListener?.let { listener ->
            runCatching { state.recycler?.viewTreeObserver?.removeOnScrollChangedListener(listener) }
        }
        state.scrollListener = null
        state.recycler = null
        state.moreEntry = null
        state.moreCircle = null
        state.moreIcon = null
        state.moreLabel = null
        state.active = false
        state.timeoutToken++
    }

    private fun openSelection(activity: Activity) {
        if (!isActivityAlive(activity)) return
        val state = stateFor(activity)
        if (state.selectionDialog?.isShowing == true) return
        // A cancelled dialog keeps no draft: the next entry starts empty.
        state.checked.clear()
        showSelection(state)
    }

    private fun refreshForAdapter(adapter: Any?) {
        if (adapter == null) return
        mainHandler.post {
            val state = states.values.firstOrNull { it.activity()?.getObjectField("x1") === adapter } ?: return@post
            refreshSelection(state)
            state.activity()?.let { positionMoreEntry(it, state) }
        }
    }

    private fun refreshSelection(state: PickerState) {
        val dialog = state.selectionDialog ?: return
        if (!dialog.isShowing) return
        dialog.dismiss()
        showSelection(state)
    }

    /** Resolves the "more contacts" page launched from our dialog, never the host's own. */
    @Suppress("DEPRECATION")
    private fun consumeMoreResult(param: im.majo.mikufans.feats.MethodHookParam) {
        val activity = param.thisObject as? Activity ?: return
        val state = states[activity] ?: return
        val request = param.args.getOrNull(0) as? Int
        if (request != MORE_REQUEST || !state.consumeMoreRequest()) return
        // The host would add this item to its single-select adapter; keep it in our list only.
        param.result = null
        val resultCode = param.args.getOrNull(1) as? Int
        if (resultCode == Activity.RESULT_OK) {
            val item = (param.args.getOrNull(2) as? Intent)?.let { intent ->
                intent.getParcelableExtra<Parcelable>("share_result")
            }
            if (item != null) {
                targetOf(item)?.let { state.checked[it.key] = it }
            }
        }
        mainHandler.post { refreshSelection(state) }
    }

    private fun contactMap(state: PickerState): LinkedHashMap<String, ShareTarget> {
        val contacts = LinkedHashMap<String, ShareTarget>()
        val activity = state.activity() ?: return contacts
        val list = activity.getObjectField("x1")?.getObjectField("c") as? List<*>
        list?.forEach { item ->
            if (item != null) targetOf(item)?.let { contacts[it.key] = it }
        }
        state.checked.forEach { (key, target) -> contacts.putIfAbsent(key, target) }
        return contacts
    }

    private fun targetOf(item: Any): ShareTarget? {
        // The "more" page returns a ShareContactItemModel under share_result.
        if (!modelClass.isInstance(item)) return null
        val type = item.getObjectField("b") as? Int ?: return null
        val id = item.getObjectField("c") as? Long ?: return null
        return ShareTarget.of(type, id, item.getObjectField("d") as? String)
    }

    private fun showSelection(state: PickerState) {
        val activity = state.activity() ?: return
        if (!isActivityAlive(activity)) return
        val entries = contactMap(state).values.toList()
        val labels = entries.map { it.name.ifBlank { it.id.toString() } }.toTypedArray()
        val checked = BooleanArray(entries.size) { entries[it].key in state.checked }
        var dialogRef: AlertDialog? = null
        fun titleText(): String = "多选好友（已选 ${state.checked.size} 人）"
        val dialog = hostDialog(activity)
            .setTitle(titleText())
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                val target = entries.getOrNull(which) ?: return@setMultiChoiceItems
                if (isChecked) state.checked[target.key] = target else state.checked.remove(target.key)
                dialogRef?.setTitle(titleText())
            }
            .setNegativeButton("取消", null)
            .setNeutralButton("更多", null)
            .setPositiveButton("下一步", null)
            .create()
        dialogRef = dialog
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { openMore(state, it) }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { confirmSelection(state) }
        }
        dialog.setOnDismissListener { if (state.selectionDialog === dialog) state.selectionDialog = null }
        state.selectionDialog = dialog
        dialog.show()
    }

    private fun openMore(state: PickerState, button: View) {
        val activity = state.activity() ?: return
        state.markMoreRequest()
        runCatching { openMoreMethod.invoke(activity) }.onFailure {
            state.clearMoreRequest()
            toast(activity, "无法打开联系人列表")
        }
        button.isEnabled = false
        mainHandler.postDelayed({
            if (state.activity()?.let(::isActivityAlive) == true) button.isEnabled = true
        }, MORE_REENABLE_MS)
    }

    private fun confirmSelection(state: PickerState) {
        val activity = state.activity() ?: return
        val selected = state.checked.values.toList()
        if (selected.isEmpty()) {
            toast(activity, "请先选择好友")
            return
        }
        state.selectionDialog?.dismiss()
        showConfirmation(state, selected)
    }

    private fun showConfirmation(state: PickerState, targets: List<ShareTarget>) {
        val activity = state.activity() ?: return
        val names = targets.joinToString("\n") { "· ${it.name.ifBlank { it.id.toString() }}" }
        val input = activity.getObjectField("r1") as? TextView
        val hasInput = !TextUtils.isEmpty(input?.text?.toString()?.trim())
        val message = buildString {
            append("将把当前视频卡片分别发送给 ${targets.size} 位好友。")
            append("\n\n").append(names)
            if (hasInput) append("\n\n输入框中的留言不会随多选发送。")
        }
        val dialog = hostDialog(activity)
            .setTitle("确认分别发送")
            .setMessage(message)
            .setNegativeButton("返回修改") { _, _ -> showSelection(state) }
            .setPositiveButton("发送", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { button ->
                button.isEnabled = false
                dialog.dismiss()
                startBatch(state, targets)
            }
        }
        dialog.setOnDismissListener { if (state.confirmationDialog === dialog) state.confirmationDialog = null }
        state.confirmationDialog = dialog
        dialog.show()
    }

    private fun startBatch(state: PickerState, targets: List<ShareTarget>) {
        val batch = MultiShareBatch(targets)
        if (batch.size == 0) return
        state.batch = batch
        state.active = true
        showProgress(state)
        sendNext(state)
    }

    private fun retryFailed(state: PickerState) {
        val batch = state.batch ?: return
        if (batch.retryFailed().isEmpty()) return
        state.active = true
        showProgress(state)
        sendNext(state)
    }

    private fun showProgress(state: PickerState) {
        val activity = state.activity() ?: return
        state.progressDialog?.dismiss()
        val dialog = hostDialog(activity)
            .setTitle("分别发送")
            .setMessage("准备发送…")
            .setCancelable(false)
            .create()
        state.progressDialog = dialog
        dialog.show()
    }

    private fun updateProgress(state: PickerState) {
        val batch = state.batch ?: return
        val attempt = state.current ?: return
        state.progressDialog?.setMessage(
            "正在发送 ${batch.position(attempt.target)}/${batch.size}\n" +
                attempt.target.name.ifBlank { attempt.target.id.toString() },
        )
    }

    private fun sendNext(state: PickerState) {
        if (!state.active) return
        val activity = state.activity()
        val batch = state.batch
        if (activity == null || !isActivityAlive(activity) || batch == null) {
            finishBatch(state)
            return
        }
        val attempt = batch.next()
        if (attempt == null) {
            if (batch.inFlight) return
            finishBatch(state)
            return
        }
        state.current = attempt
        updateProgress(state)
        val item = findHostItem(activity, attempt.target)
        val conversation = conversationFor(item, attempt.target)
        if (conversation == null) {
            batch.finish(attempt.target, attempt.attempt, ShareOutcome.FAILED, "会话不匹配")
            mainHandler.post { sendNext(state) }
            return
        }
        dispatch(state, attempt, conversation)
    }

    private fun findHostItem(activity: Activity, target: ShareTarget): Any? {
        val list = activity.getObjectField("x1")?.getObjectField("c") as? List<*> ?: return null
        return list.firstOrNull { item ->
            item != null && item.getObjectField("b") == target.type && item.getObjectField("c") == target.id
        }
    }

    /**
     * Uses the already resolved conversation or builds the same
     * Conversation(type, talkerId) shape the host uses (IMChatUtils.c).
     * A conversation that is not a private chat with exactly this target is
     * refused. The item may be absent when it was added through the "more"
     * contacts result, which we keep out of the host's single-select adapter.
     */
    private fun conversationFor(item: Any?, target: ShareTarget): Any? {
        val existing = item?.getObjectField("g")
        if (existing != null) {
            return existing.takeIf { matchesConversation(it, target) }
        }
        val type = CONVERSATION.from(classLoader) ?: return null
        val constructor = type.declaredConstructors.firstOrNull {
            it.parameterCount == 2 &&
                it.parameterTypes[0] == Integer.TYPE &&
                it.parameterTypes[1] == java.lang.Long.TYPE
        } ?: return null
        val created = runCatching {
            constructor.apply { isAccessible = true }.newInstance(ShareTarget.PRIVATE_CHAT, target.id)
        }.getOrNull() ?: return null
        return created.takeIf { matchesConversation(it, target) }
    }

    private fun matchesConversation(conversation: Any, target: ShareTarget): Boolean =
        MultiShareRules.conversationMatches(
            conversation.callMethod("getType") as? Int,
            (conversation.callMethod("getReceiveId") as? Number)?.toLong(),
            target,
        )

    private fun dispatch(state: PickerState, attempt: ShareAttempt, conversation: Any) {
        val activity = state.activity() ?: return finishBatch(state)
        val batch = state.batch ?: return
        state.sending = true
        val callback = Proxy.newProxyInstance(classLoader, arrayOf(callbackClass)) { _, method, args ->
            when (method.name) {
                "Q0" -> {
                    val code = args?.getOrNull(0) as? Int
                    val type = args?.getOrNull(1) as? Int
                    val id = (args?.getOrNull(2) as? Number)?.toLong()
                    mainHandler.post {
                        if (!state.sending || state.current !== attempt) return@post
                        val matched = MultiShareRules.receiptConfirms(code, type, id, attempt.target)
                        batch.finish(
                            attempt.target, attempt.attempt,
                            if (matched) ShareOutcome.SENT else ShareOutcome.UNKNOWN,
                            if (matched) null else "回执不匹配",
                        )
                        completeAttempt(state)
                    }
                }
                "p5" -> {
                    val detail = args?.getOrNull(3) as? String
                    mainHandler.post {
                        if (!state.sending || state.current !== attempt) return@post
                        batch.finish(attempt.target, attempt.attempt, ShareOutcome.FAILED, detail ?: "发送失败")
                        completeAttempt(state)
                    }
                }
                "U0" -> null
                else -> null
            }
        }
        val presenter = runCatching {
            presenterClass.getDeclaredConstructor(callbackClass)
                .apply { isAccessible = true }
                .newInstance(callback)
        }.getOrNull()
        if (presenter == null) {
            batch.finish(attempt.target, attempt.attempt, ShareOutcome.FAILED, "无法创建发送器")
            state.sending = false
            mainHandler.post { sendNext(state) }
            return
        }
        presenter.setObjectField("b", activity.getObjectField("C1")?.callMethod("w"))
        val token = ++state.timeoutToken
        mainHandler.postDelayed({
            if (state.timeoutToken != token || !state.sending) return@postDelayed
            batch.finish(attempt.target, attempt.attempt, ShareOutcome.UNKNOWN, "等待回执超时")
            completeAttempt(state)
        }, SEND_TIMEOUT_MS)
        runCatching { sendCardMethod.invoke(presenter, conversation) }.onFailure {
            state.timeoutToken++
            batch.finish(attempt.target, attempt.attempt, ShareOutcome.UNKNOWN, "发送异常")
            completeAttempt(state)
        }
    }

    private fun completeAttempt(state: PickerState) {
        if (!state.sending) return
        state.sending = false
        state.timeoutToken++
        state.current = null
        sendNext(state)
    }

    private fun finishBatch(state: PickerState) {
        state.active = false
        state.sending = false
        state.current = null
        state.timeoutToken++
        state.progressDialog?.dismiss()
        state.progressDialog = null
        val batch = state.batch ?: return
        if (MultiShareRules.exitFor(batch.summary()) == BatchExit.SHARE_SUCCESS) {
            completeShare(state)
            return
        }
        showResults(state, batch)
    }

    /**
     * Every recipient confirmed, including after retries: use the host's own
     * success result so the share origin is not left cancelled. If Q0 cannot
     * be invoked, set the same result fields manually and finish.
     */
    private fun completeShare(state: PickerState) {
        val activity = state.activity() ?: return
        state.batch = null
        state.checked.clear()
        val routed = runCatching {
            val method = shareSuccessMethod ?: error("Q0 unavailable")
            method.invoke(activity, 1, 1, 0L)
        }.isSuccess
        if (routed || activity.isFinishing) return
        runCatching {
            activity.setResult(
                1,
                Intent().apply {
                    putExtra("share_result", 1)
                    putExtra("share_to_where", 1)
                    putExtra("share_to_id", 0L)
                },
            )
            activity.finish()
        }
    }

    private fun showResults(state: PickerState, batch: MultiShareBatch) {
        val activity = state.activity() ?: return
        val summary = batch.summary()
        val message = buildString {
            append("已发送 ${summary.sent}，失败 ${summary.failed}，未确认 ${summary.unknown}")
            append("\n\n")
            append(batch.lines().joinToString("\n"))
            if (summary.unknown > 0) append("\n\n未确认的消息不会自动重发。")
            if (summary.hasRetryable) append("\n失败项可重试。")
        }
        val dialog = hostDialog(activity)
            .setTitle("发送结果")
            .setMessage(message)
            .setPositiveButton("关闭", null)
            .apply { if (summary.hasRetryable) setNeutralButton("重试失败项", null) }
            .create()
        dialog.setOnShowListener {
            if (summary.hasRetryable) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                    retryFailed(state)
                    dialog.dismiss()
                }
            }
        }
        dialog.setOnDismissListener {
            if (state.resultsDialog === dialog) {
                state.resultsDialog = null
                if (!state.active && state.batch === batch) state.batch = null
                state.checked.clear()
            }
        }
        state.resultsDialog = dialog
        dialog.show()
    }

    private fun toast(activity: Activity, message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    private inner class PickerState(activity: WeakReference<Activity>) {
        private val activityRef = activity
        val checked = LinkedHashMap<String, ShareTarget>()
        var selectionDialog: AlertDialog? = null
        var confirmationDialog: AlertDialog? = null
        var progressDialog: AlertDialog? = null
        var resultsDialog: AlertDialog? = null
        var batch: MultiShareBatch? = null
        var active = false
        var sending = false
        var current: ShareAttempt? = null
        var timeoutToken = 0
        var moreEntry: View? = null
        var moreCircle: View? = null
        var moreIcon: ImageView? = null
        var moreLabel: TextView? = null
        var recycler: ViewGroup? = null
        var scrollListener: ViewTreeObserver.OnScrollChangedListener? = null
        var labelSize = -1f
        var labelColor = 0
        var labelId = 0
        var avatarId = 0
        var rightReserve = 0
        var circleSize = 0
        var labelMaxWidth = 0
        private var moreRequestedAt = 0L

        fun activity(): Activity? = activityRef.get()?.takeIf(::isActivityAlive)

        fun markMoreRequest() {
            moreRequestedAt = SystemClock.uptimeMillis()
        }

        fun clearMoreRequest() {
            moreRequestedAt = 0L
        }

        fun consumeMoreRequest(): Boolean {
            val requested = moreRequestedAt
            moreRequestedAt = 0L
            return requested != 0L && SystemClock.uptimeMillis() - requested <= MORE_REQUEST_TTL_MS
        }
    }

    private companion object {
        const val HOST = "com.bilibili.app.in"
        const val ACTIVITY = "com.bilibili.bplus.im.share.IMShareEntryActivity"
        const val ADAPTER = "com.bilibili.bplus.im.share.a"
        const val PRESENTER = "com.bilibili.bplus.im.share.f"
        const val CALLBACK = "com.bilibili.bplus.im.share.d"
        const val MODEL = "com.bilibili.bplus.im.share.ShareContactItemModel"
        const val CONVERSATION = "com.bilibili.bplus.im.entity.Conversation"
        const val MORE_ENTRY_TAG = "im.majo.mikufans.multi_share"
        const val CIRCLE_TAG = "im.majo.mikufans.multi_share_circle"
        const val ICON_TAG = "im.majo.mikufans.multi_share_icon"
        const val LABEL_TAG = "im.majo.mikufans.multi_share_label"
        const val MORE_ITEM_TYPE = 3
        const val RIGHT_RESERVE_DP = 52
        const val MORE_REQUEST = 291
        const val SEND_TIMEOUT_MS = 20_000L
        const val MORE_REENABLE_MS = 1_000L
        const val MORE_REQUEST_TTL_MS = 300_000L
        const val ALIGN_CHECKS = 16
        const val ALIGN_INTERVAL_MS = 100L
    }
}
