package com.ammaclose.app

import android.Manifest
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.savedstate.*
import com.ammaclose.app.data.LocalStore
import com.ammaclose.app.data.MockCloseServices
import com.ammaclose.app.media.AudioController
import com.ammaclose.app.ui.*
import kotlinx.coroutines.*
import java.io.File

@androidx.annotation.RequiresApi(33)
class FloatingVoiceService : AccessibilityService(), LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = saved.savedStateRegistry
    private val audio by lazy { AudioController(this) }
    private val store by lazy { LocalStore(this) }
    private val services = MockCloseServices()
    private val session = VoiceSession()
    private var task: Job? = null
    private var finishSignal = CompletableDeferred<Unit>()
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private var overlay: MicWindow? = null
    private val position by lazy { getSharedPreferences("mic_position", MODE_PRIVATE) }
    private var editor: InputMethod? = null
    private var refresh: Job? = null
    private var anchor: Anchor? = null
    private data class Anchor(val app: Int, val keyboard: Int, val bottom: Int)
    private var status by mutableStateOf("")
    private var recording by mutableStateOf(false)
    private var processing by mutableStateOf(false)

    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        registry.currentState = Lifecycle.State.RESUMED
        schedule()
    }

    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this@FloatingVoiceService) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            super.onStartInput(attribute, restarting)
            hide()
            schedule()
        }

        override fun onFinishInput() {
            hide()
            super.onFinishInput()
        }

        override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
            candidatesStart: Int, candidatesEnd: Int) {
            super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
            if ((recording || processing) && (oldSelStart != newSelStart || oldSelEnd != newSelEnd)) reset()
        }
    }.also { editor = it }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) schedule()
    }

    private fun schedule() {
        refresh?.cancel()
        refresh = lifecycleScope.launch {
            delay(60)
            update()
        }
    }

    // Only window metadata is needed. Never request roots, nodes or surrounding text.
    private fun location(): Anchor? {
        if (!supported()) return null
        val list = windows
        val app = list.firstOrNull { it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?: return null
        val ime = list.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            ?: return null
        val bounds = Rect()
        ime.getBoundsInScreen(bounds)
        val screen = wm.currentWindowMetrics.bounds
        val bottom = VoicePolicy.bottomOffset(screen.height(), bounds.top, resources.displayMetrics.density)
            ?: return null
        return Anchor(app.id, ime.id, bottom)
    }

    private fun update() {
        val next = location()
        if (next == null) { hide(); return }
        if (anchor == next && overlay != null) return
        if (anchor?.app != next.app || anchor?.keyboard != next.keyboard) hide()
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or
                (if (micEdge(position.getFloat("x", 0f)) == 1f) Gravity.LEFT else Gravity.RIGHT)
            setFitInsetsTypes(0)
            x = (8 * resources.displayMetrics.density).toInt()
            y = next.bottom
        }
        anchor = next
        try {
            val existing = overlay
            if (existing != null) existing.place()
            else {
                val view = MicWindow()
                wm.addView(view, layout)
                overlay = view
            }
        } catch (_: WindowManager.BadTokenException) { hide() }
    }

    private inner class MicWindow : FrameLayout(this@FloatingVoiceService) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val params get() = layoutParams as WindowManager.LayoutParams
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private var movable = false
        private var settling: ValueAnimator? = null
        private var interruptedSnap = false
        private var span = 0
        private val fromLeft get() = (params.gravity and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.LEFT
        private val rightOffset get() = if (fromLeft) span - params.x else params.x
        private lateinit var horizontal: MicAxis
        private lateinit var vertical: MicAxis

        init {
            setViewTreeLifecycleOwner(this@FloatingVoiceService)
            setViewTreeSavedStateRegistryOwner(this@FloatingVoiceService)
            addView(panel(), LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
                if (r - l != oldR - oldL || b - t != oldB - oldT) place()
            }
        }

        // Refit expanded recording controls without overwriting the saved mic location.
        fun place() {
            val target = anchor ?: return
            if (dragging || !isAttachedToWindow || width == 0 || height == 0) return
            settling?.cancel()
            val metrics = wm.currentWindowMetrics
            val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            span = metrics.bounds.width() - width
            val margin = (8 * resources.displayMetrics.density).toInt()
                .coerceAtMost(((span - bars.left - bars.right) / 2).coerceAtLeast(0))
            horizontal = MicAxis(bars.right + margin, span - bars.left - margin)
            vertical = MicAxis(bars.bottom, metrics.bounds.height() - bars.top - height)
            val edge = micEdge(position.getFloat("x", 0f))
            val y = if (position.contains("y")) vertical.restore(position.getFloat("y", 0f))
                else vertical.move(target.bottom, 0f)
            move(horizontal.restore(edge), y, edge == 1f)
        }

        private fun move(right: Int, y: Int, left: Boolean = fromLeft) {
            val layout = params
            // Anchor to the chosen side before opening the panel so an expanded
            // left-side mic cannot jump right when the compact button returns.
            val gravity = Gravity.BOTTOM or (if (left) Gravity.LEFT else Gravity.RIGHT)
            val x = if (left) span - right else right
            if (layout.x == x && layout.y == y && layout.gravity == gravity) return
            layout.gravity = gravity
            layout.x = x
            layout.y = y
            wm.updateViewLayout(this, layout)
        }

        private fun dock() {
            val start = rightOffset
            val y = params.y
            val edge = micEdge(horizontal.fraction(start))
            val end = horizontal.restore(edge)
            position.edit().putFloat("x", edge).putFloat("y", vertical.fraction(y)).apply()
            if (start == end || !ValueAnimator.areAnimatorsEnabled()) {
                move(end, y, edge == 1f)
                return
            }
            settling = ValueAnimator.ofInt(start, end).apply {
                duration = RESPONSE.toLong()
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { frame ->
                    if (isAttachedToWindow) move(frame.animatedValue as Int, y, edge == 1f)
                }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            settling?.cancel()
            super.onDetachedFromWindow()
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    interruptedSnap = settling?.isStarted == true
                    settling?.cancel()
                    movable = !recording && !processing && status.isEmpty() && ::vertical.isInitialized
                    dragging = false
                    downX = event.rawX
                    downY = event.rawY
                    startX = rightOffset
                    startY = params.y
                }
                MotionEvent.ACTION_MOVE -> if (movable) {
                    // Local coordinates change as the window follows the finger.
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && exceedsTapRange(dx, dy, slop)) {
                        dragging = true
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        try { super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
                    }
                    if (dragging) {
                        move(horizontal.move(startX, dx), vertical.move(startY, dy))
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                    dragging = false
                    if (event.actionMasked == MotionEvent.ACTION_UP) dock() else place()
                    return true
                } else if (movable && interruptedSnap) {
                    // A tap can interrupt a snap before the next frame. Settle the
                    // saved edge even if Android cancels that tap or the mic is busy.
                    place()
                }
            }
            return dragging || super.dispatchTouchEvent(event)
        }
    }

    private fun hide() {
        refresh?.cancel()
        refresh = null
        anchor = null
        reset()
        overlay?.let { if (it.isAttachedToWindow) wm.removeViewImmediate(it) else runCatching { wm.removeView(it) } }
        overlay = null
    }

    private fun supported(): Boolean {
        val input = editor ?: return false
        val info = input.currentInputEditorInfo ?: return false
        return input.currentInputStarted && input.currentInputConnection != null &&
            getSystemService(PowerManager::class.java).isInteractive &&
            store.assistantEnabled && store.onboarded &&
            !getSystemService(KeyguardManager::class.java).isDeviceLocked &&
            !info.packageName.isNullOrBlank() &&
            VoicePolicy.accepts(info.inputType, info.imeOptions,
                listOfNotNull(info.hintText, info.label, info.fieldName, info.privateImeOptions).joinToString(" "))
    }

    private fun reset(reason: String = "") {
        session.reset()
        task?.cancel()
        task = null
        audio.cancel()
        recording = false
        processing = false
        status = reason
    }

    override fun onInterrupt() = hide()

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        hide()
        schedule()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hide()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        hide()
        registry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private fun begin() {
        val target = anchor ?: return
        if (recording || processing || location() != target) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status = "Allow the mic in Sideby settings"
            return
        }
        reset()
        val keepAudio = store.saveHistory
        val ticket = session.reset()
        val signal = CompletableDeferred<Unit>()
        finishSignal = signal
        val input = editor ?: return
        val info = input.currentInputEditorInfo ?: return
        val connection = input.currentInputConnection ?: return
        task = lifecycleScope.launch {
            var file: File? = null
            try {
                file = File.createTempFile("voice-", ".m4a", cacheDir)
                audio.start(file)
                recording = true
                val finished = withTimeoutOrNull(29_000) {
                    signal.await()
                    true
                } ?: false
                if (!finished) {
                    reset("Time limit reached. Try again.")
                    return@launch
                }
                if (audio.finish() == null || file.length() == 0L) {
                    reset("Speak a little longer")
                    return@launch
                }
                processing = true
                recording = false
                delay(750)
                val text = services.transcribe(file)
                // Reuse the simulated transcript. A title failure must never lose the audio.
                val title = if (keepAudio && store.saveHistory) {
                    try { services.title(text).trim() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { "" }
                } else ""
                val allowed = location() == target && editor === input &&
                    input.currentInputEditorInfo === info
                val inserted = session.insert(ticket, allowed, text) {
                    connection.commitText(it, 1, null)
                    true // Android posts this asynchronously. The user checks the draft.
                }
                status = when (finishHistory(inserted, keepAudio, store.saveHistory) {
                    store.saveAssistantRecording(file, title)
                }) {
                    HistoryResult.REJECTED -> "Check the field before retrying"
                    HistoryResult.SAVE_FAILED -> "Review your draft · Audio not saved"
                    HistoryResult.SAVED, HistoryResult.DISABLED -> "Review your draft"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (session.current(ticket)) status = if (processing) "Processing failed" else "Mic unavailable"
            } finally {
                if (task === coroutineContext.job || session.current(ticket)) {
                    audio.cancel()
                    recording = false
                    processing = false
                }
                file?.delete()
            }
        }
    }

    private fun panel() = ComposeView(this).apply {
        setContent {
            AmmaTheme {
                Box(Modifier.padding(5.dp), Alignment.CenterEnd) {
                    val mode = when {
                        recording -> "record"
                        processing -> "process"
                        status.isNotEmpty() -> "notice"
                        else -> "ready"
                    }
                    // This is a WRAP_CONTENT system window. Animating measured size
                    // makes WindowManager resize and reposition the surface on every
                    // frame. Measure the destination once and animate pixels only.
                    val compact = mode == "ready"
                    val motion = motionEnabled()
                    val scale = remember(compact, motion) {
                        Animatable(if (!motion) 1f else if (compact) .96f else .93f)
                    }
                    val pivot = remember(compact) {
                        TransformOrigin(1f - micEdge(position.getFloat("x", 0f)), 1f - position.getFloat("y", 0f))
                    }
                    LaunchedEffect(scale) {
                        if (motion) scale.animateTo(1f, tween(RESPONSE, easing = LinearOutSlowInEasing))
                    }
                    Surface(modifier = Modifier.width(if (compact) target else 260.dp)
                        .graphicsLayer {
                            transformOrigin = pivot
                            scaleX = scale.value
                            scaleY = scale.value
                        }, shape = RoundedCornerShape(24.dp),
                        color = Palette.raised, shadowElevation = 4.dp) {
                        Box(contentAlignment = Alignment.Center) {
                            when (mode) {
                                "record" -> Column(full.padding(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    Note(if (store.saveHistory) "Demo · Sample draft, saves audio" else "Demo · History off")
                                    Recording(audio::peak, { reset() }, {
                                        if (recording) {
                                            processing = true
                                            recording = false
                                            finishSignal.complete(Unit)
                                        }
                                    })
                                }
                                "process" -> Row(Modifier.padding(horizontal = 12.dp).arrive(distance = 3.dp),
                                    verticalAlignment = center, horizontalArrangement = gap(2)) {
                                    Busy()
                                    Box(Modifier.weight(1f, fill = false)) { Note("Processing sample") }
                                    Link("Cancel") { reset() }
                                }
                                "notice" -> Row(Modifier.padding(horizontal = 8.dp).arrive(distance = 3.dp),
                                    verticalAlignment = center, horizontalArrangement = gap(1)) {
                                    Round("cancel", "Dismiss", { reset() })
                                    if (status.startsWith("Review your draft")) Glyph("check", side = 20.dp)
                                    Box(Modifier.weight(1f, fill = false).widthIn(max = 150.dp)
                                        .semantics { liveRegion = LiveRegionMode.Polite }) { Note(status) }
                                    if (!status.startsWith("Review your draft")) Link("Retry", ::begin)
                                }
                                else -> Round("mic", "Sideby microphone · Demo", ::begin, dark = true)
                            }
                        }
                    }
                }
                LaunchedEffect(status) {
                    if (status == "Review your draft") {
                        delay(1500)
                        status = ""
                    }
                }
            }
        }
    }
}
