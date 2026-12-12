package com.openminis.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.Path
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import com.openminis.app.devicecontrol.A11yHealthMonitor
import com.openminis.app.devicecontrol.NodeRef
import com.openminis.app.devicecontrol.TreeFingerprint
import com.openminis.app.logging.AppLogger
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.TimeUnit

class MinisAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "MinisA11y"
        const val SERVICE_ID = "com.openminis.app/.accessibility.MinisAccessibilityService"
        private const val EVENT_RING_CAP = 1024

        @Volatile
        private var _instance: MinisAccessibilityService? = null

        fun getInstance(): MinisAccessibilityService? = _instance
    }

    data class RecordedEvent(
        val type: String,
        val packageName: String?,
        val className: String?,
        val text: String?,
        val timestamp: Long,
    )

    private val eventRing = ConcurrentLinkedQueue<RecordedEvent>()
    private val eventListeners = CopyOnWriteArrayList<(RecordedEvent) -> Unit>()

    val nodeRegistry: NodeRegistry = NodeRegistry()

    private val uiChangeSeq = AtomicLong(0)

    override fun onCreate() {
        super.onCreate()
        _instance = this
        AppLogger.info(TAG, "service created")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance = this
        AppLogger.info(TAG, "service connected (manufacturer=${android.os.Build.MANUFACTURER})")
        A11yHealthMonitor.onServiceConnected()
        // Board 07 full rewalk: a reconnect cannot tell "never dispatched"
        // from "dispatched, callback lost". Every still-SENT gesture becomes
        // UNKNOWN_OUTCOME and must never be replayed.
        val reconcile = com.openminis.app.devicecontrol.DeviceOutcomePolicy.gestureLedger
            .reconcile(emptySet())
        if (reconcile.unknownIds.isNotEmpty()) {
            AppLogger.warning(
                TAG,
                "gesture reconnect: unknown=${reconcile.unknownIds.size} " +
                    "replayRefused=${reconcile.replayRefusals} lateAcks=${reconcile.lateAcks}",
            )
        }
        try {
            AccessibilityRecoveryManager.markGranted(this)
            AccessibilityRecoveryManager.refreshRevokedState(this)
        } catch (t: Throwable) {
            AppLogger.warning(TAG, "markGranted failed: ${t.message}")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val rec = RecordedEvent(
            type = AccessibilityEvent.eventTypeToString(event.eventType),
            packageName = event.packageName?.toString(),
            className = event.className?.toString(),
            text = event.text?.joinToString(" ") { it?.toString() ?: "" }?.takeIf { it.isNotBlank() },
            timestamp = System.currentTimeMillis(),
        )
        uiChangeSeq.incrementAndGet()
        eventRing.offer(rec)
        while (eventRing.size > EVENT_RING_CAP) eventRing.poll()
        for (listener in eventListeners) {
            try { listener(rec) } catch (_: Throwable) {}
        }
    }

    override fun onInterrupt() {
        A11yHealthMonitor.onTransientUnbind()
        AppLogger.info(TAG, "service interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        A11yHealthMonitor.onTransientUnbind()
        com.openminis.app.devicecontrol.DeviceOutcomePolicy.gestureLedger
            .disconnect("service-unbind")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        A11yHealthMonitor.onServiceLost()
        com.openminis.app.devicecontrol.DeviceOutcomePolicy.gestureLedger
            .disconnect("service-destroy")
        if (_instance === this) _instance = null
        eventRing.clear()
        nodeRegistry.clear()
        eventListeners.clear()
        AppLogger.info(TAG, "service destroyed")
    }

    fun uiChangeSequence(): Long = uiChangeSeq.get()

    /** A locked or sleeping device must not collect "successful" fake gestures. */
    fun isDeviceInteractive(): Boolean {
        return try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val awake = pm?.isInteractive ?: true
            val locked = km?.isKeyguardLocked ?: false
            awake && !locked
        } catch (_: Throwable) {
            true
        }
    }

    /** Every window, including the IME: the observation half of the forest. */
    fun windowForest(): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>()
        try {
            for (w in windows ?: emptyList()) {
                out.add(mapOf(
                    "windowId" to w.id,
                    "type" to w.type,
                    "focused" to w.isFocused,
                    "active" to w.isActive,
                    "layer" to w.layer,
                ))
            }
        } catch (_: Throwable) {}
        return out
    }

    fun treeFingerprint(): String {
        val refs = ArrayList<NodeRef>(256)
        for (root in rootNodes()) collectRefs(root, 0, 12, 0, refs, 256)
        return TreeFingerprint.of(refs)
    }

    private fun collectRefs(
        node: AccessibilityNodeInfo?,
        depth: Int,
        maxDepth: Int,
        ordinal: Int,
        out: MutableList<NodeRef>,
        cap: Int,
    ) {
        if (node == null || depth > maxDepth || out.size >= cap) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        var flags = 0
        if (node.isClickable) flags = flags or 1
        if (node.isScrollable) flags = flags or 2
        if (node.isEditable) flags = flags or 4
        if (node.isCheckable && node.isChecked) flags = flags or 8
        out.add(
            NodeRef(
                windowType = "window-${node.windowId}",
                windowId = node.windowId,
                pkg = node.packageName?.toString().orEmpty(),
                className = node.className?.toString().orEmpty(),
                resourceId = node.viewIdResourceName.orEmpty(),
                label = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty(),
                structurePath = "$depth/$ordinal",
                siblingOrdinal = ordinal,
                bounds = "${rect.left},${rect.top},${rect.right},${rect.bottom}",
                flags = flags,
            ),
        )
        for (i in 0 until node.childCount) {
            collectRefs(node.getChild(i), depth + 1, maxDepth, i, out, cap)
        }
    }

    fun snapshotEvents(): List<RecordedEvent> = eventRing.toList()

    fun addEventListener(listener: (RecordedEvent) -> Unit) {
        eventListeners.add(listener)
    }

    fun removeEventListener(listener: (RecordedEvent) -> Unit) {
        eventListeners.remove(listener)
    }

    /**
     * Active window first, IME window last (it only carries the keyboard).
     * Without this a floating panel or the keyboard tree can shadow the app.
     */
    fun rootNodes(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        try {
            val all = windows ?: emptyList()
            all.sortedWith(
                compareByDescending<android.view.accessibility.AccessibilityWindowInfo> { it.isActive }
                    .thenByDescending { it.isFocused }
                    .thenBy { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD },
            ).forEach { w ->
                if (w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD) return@forEach
                w.root?.let { out.add(it) }
            }
        } catch (_: Throwable) {}
        if (out.isEmpty()) {
            try { rootInActiveWindow?.let { out.add(it) } } catch (_: Throwable) {}
        }
        return out
    }

    fun windowInfos(): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>()
        try {
            for (w in windows ?: emptyList()) {
                out.add(mapOf(
                    "windowId" to w.id,
                    "type" to when (w.type) {
                        android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION -> "application"
                        android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
                        android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "input_method"
                        android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "overlay"
                        else -> "other"
                    },
                    "title" to (w.title?.toString() ?: ""),
                    "focused" to w.isFocused,
                    "active" to w.isActive,
                ))
            }
        } catch (_: Throwable) {}
        return out
    }

    fun foregroundPackage(): Pair<String?, String?> {
        return try {
            val r = rootInActiveWindow
            (r?.packageName?.toString()) to (r?.className?.toString())
        } catch (_: Throwable) { null to null }
    }

    fun dispatchSimpleGesture(path: Path, startTime: Long, durationMs: Long, timeoutMs: Long = 5000): Boolean {
        if (!isDeviceInteractive()) return false
        val ledger = com.openminis.app.devicecontrol.DeviceOutcomePolicy.gestureLedger
        val gestureId = ledger.sent(
            "dispatchSimpleGesture",
            com.openminis.app.devicecontrol.DeviceOutcomePolicy.SideEffect.UNKNOWN,
        )
        val stroke = GestureDescription.StrokeDescription(path, startTime, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val done = java.util.concurrent.CountDownLatch(1)
        val ok = booleanArrayOf(false)
        val callback = object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) {
                ledger.acked(gestureId); ok[0] = true; done.countDown()
            }
            override fun onCancelled(g: GestureDescription?) {
                ledger.cancelled(gestureId); ok[0] = false; done.countDown()
            }
        }
        Handler(Looper.getMainLooper()).post { dispatchGesture(gesture, callback, null) }
        val settled = done.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (!settled) ledger.unknown(gestureId, "gesture-callback-timeout")
        return settled && ok[0]
    }

    fun dispatchPinch(cx: Float, cy: Float, scale: Float, durationMs: Long): Boolean {
        val initialOffset = 200f
        val finalOffset = (initialOffset * scale).coerceAtLeast(20f)
        val (s0, e0) = if (scale > 1f) {
            (cx - finalOffset to cy) to (cx - initialOffset to cy)
        } else {
            (cx - initialOffset to cy) to (cx - finalOffset to cy)
        }
        val (s1, e1) = if (scale > 1f) {
            (cx + finalOffset to cy) to (cx + initialOffset to cy)
        } else {
            (cx + initialOffset to cy) to (cx + finalOffset to cy)
        }
        val p0 = Path().apply { moveTo(s0.first, s0.second); lineTo(e0.first, e0.second) }
        val p1 = Path().apply { moveTo(s1.first, s1.second); lineTo(e1.first, e1.second) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p0, 0, durationMs))
            .addStroke(GestureDescription.StrokeDescription(p1, 0, durationMs))
            .build()
        val ledger = com.openminis.app.devicecontrol.DeviceOutcomePolicy.gestureLedger
        val gestureId = ledger.sent(
            "dispatchPinch",
            com.openminis.app.devicecontrol.DeviceOutcomePolicy.SideEffect.UNKNOWN,
        )
        val done = java.util.concurrent.CountDownLatch(1)
        val ok = booleanArrayOf(false)
        Handler(Looper.getMainLooper()).post {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    ledger.acked(gestureId); ok[0] = true; done.countDown()
                }
                override fun onCancelled(g: GestureDescription?) {
                    ledger.cancelled(gestureId); ok[0] = false; done.countDown()
                }
            }, null)
        }
        val settled = done.await(durationMs + 2000, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (!settled) ledger.unknown(gestureId, "pinch-callback-timeout")
        return settled && ok[0]
    }

    data class ShotResult(
        val bitmap: Bitmap?,
        val errorCode: String? = null,
        val errorMessage: String? = null,
    )

    @RequiresApi(Build.VERSION_CODES.R)
    fun captureScreenshot(displayId: Int = Display.DEFAULT_DISPLAY, timeoutMs: Long = 5_000): ShotResult {
        if (!isDeviceInteractive()) {
            return ShotResult(null, "DEVICE_NOT_INTERACTIVE", "the device is locked or asleep")
        }
        val done = CountDownLatch(1)
        val resultRef = java.util.concurrent.atomic.AtomicReference(
            ShotResult(null, "TIMEOUT", "takeScreenshot timed out")
        )
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            takeScreenshot(displayId, executor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val hwBuffer: HardwareBuffer = screenshot.hardwareBuffer
                        val cs: ColorSpace? = screenshot.colorSpace
                        val bmp = Bitmap.wrapHardwareBuffer(hwBuffer, cs)
                        try { hwBuffer.close() } catch (_: Throwable) {}
                        if (bmp == null) {
                            resultRef.set(ShotResult(null, "DECODE_FAILED", "wrapHardwareBuffer returned null"))
                        } else {
                            val sw = bmp.copy(Bitmap.Config.ARGB_8888, false)
                            bmp.recycle()
                            resultRef.set(ShotResult(sw))
                        }
                    } catch (t: Throwable) {
                        resultRef.set(ShotResult(null, "DECODE_FAILED", "${t.javaClass.simpleName}: ${t.message ?: ""}"))
                    } finally {
                        done.countDown()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    resultRef.set(ShotResult(null, "TAKE_SCREENSHOT_FAILED", "takeScreenshot error code=$errorCode"))
                    done.countDown()
                }
            })
            if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                AppLogger.warning(TAG, "takeScreenshot timed out after ${timeoutMs}ms")
            }
        } catch (t: Throwable) {
            resultRef.set(ShotResult(null, "INTERNAL", "${t.javaClass.simpleName}: ${t.message ?: ""}"))
        } finally {
            executor.shutdown()
        }
        return resultRef.get()
    }

    /**
     * Types into a field the way a person would: focus it first (a field that is
     * not focused silently drops ACTION_SET_TEXT on many IMEs), then set the text;
     * when an app ignores SET_TEXT, fall back to clipboard + ACTION_PASTE.
     */
    fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (!node.isFocused) {
            val r = android.graphics.Rect()
            node.getBoundsInScreen(r)
            val path = Path().apply {
                moveTo(r.centerX().toFloat(), r.centerY().toFloat())
                lineTo(r.centerX() + 0.1f, r.centerY() + 0.1f)
            }
            dispatchSimpleGesture(path, 0L, 40L)
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
        if (text.isEmpty()) return false
        return runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("minis", text))
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }.getOrDefault(false)
    }

    /**
     * A view container is usually the clickable one, not the label a caller
     * points at, so walk up until something accepts the click. Screen
     * coordinates stay as the last resort.
     */
    fun tapClickable(node: AccessibilityNodeInfo, longClick: Boolean = false): Boolean {
        val action = if (longClick) AccessibilityNodeInfo.ACTION_LONG_CLICK
                     else AccessibilityNodeInfo.ACTION_CLICK
        var cur: AccessibilityNodeInfo? = node
        var hops = 0
        while (cur != null && hops < 6) {
            val clickable = if (longClick) cur.isLongClickable else cur.isClickable
            if (clickable) {
                cur.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
                if (cur.performAction(action)) return true
            }
            cur = cur.parent
            hops++
        }
        return false
    }

    /** ENTER on the focused field: submit search boxes without a key event. */
    fun pressEnter(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val roots = rootNodes()
        for (root in roots) {
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: continue
            if (focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return true
        }
        return false
    }
}
