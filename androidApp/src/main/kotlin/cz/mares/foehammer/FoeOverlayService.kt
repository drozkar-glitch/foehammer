package cz.mares.foehammer

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class FoeOverlayService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var windowManager: WindowManager? = null

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelRoot: FrameLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null

    private var inActualFoeGame = false
    private var manualPreviewActive = false
    private var isPanelOpen = false
    private var isScanning = false
    private var isInjectingFp = false
    private var isOwnerMode = false

    private var lastScreenshotW = 0
    private var lastScreenshotH = 0
    private var scanEpoch = 0L
    private var suppressAutoScanUntilMs = 0L
    private var nonGbScreenCount = 0

    private var customPadOpen = false
    private var customPadText = ""
    private val ownerEditPlaces = mutableSetOf(1)

    private var currentBuilding: FoeBuilding = FoeBuildingsCatalog.byId("arc")
    private var targetLevel: Int = 100
    private var forcedTier: PrestigeTier? = null
    private var totalLevelFp: Int = 8670
    private var currentTotalFp: Int = 0
    private var ownerFp: Int = 0
    private var mergedInvestors: List<Int> = emptyList()
    private var lastMergeSignature: String = ""
    private var lastWindowKey: String = ""
    private var dismissedWindowKey: String = ""
    private val selectedThreadPlaces = mutableSetOf(1, 2, 3, 4, 5, 6, 7)

    override fun onServiceConnected() {
        super.onServiceConnected()
        AndroidBridgeHolder.init(applicationContext)
        AndroidBridgeHolder.serviceRunning = true
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        AndroidBridgeHolder.onSettingsUpdated = {
            serviceScope.launch {
                syncVisibility()
                if (isPanelOpen) renderPanel()
            }
        }
        AndroidBridgeHolder.onPreviewRequested = {
            serviceScope.launch {
                manualPreviewActive = true
                syncVisibility()
                openPanel()
            }
        }

        syncVisibility()
        startAutoScanLoop()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: ""

        if (pkg == packageName) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                cls.contains("MainActivity")
            ) {
                inActualFoeGame = false
                syncVisibility()
            }
            return
        }

        if (isIgnoredOverlayOrSystemPackage(pkg, cls)) {
            return
        }

        if (isFoePackage(pkg)) {
            manualPreviewActive = false
            if (!inActualFoeGame || bubbleView == null) {
                inActualFoeGame = true
                syncVisibility()
            }
            return
        }

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (inActualFoeGame || manualPreviewActive) {
                inActualFoeGame = false
                manualPreviewActive = false
                syncVisibility()
            }
        }
    }

    private fun isFoePackage(pkg: String): Boolean =
        pkg.contains("foeandroid", ignoreCase = true) ||
            pkg.contains("forgeofempires", ignoreCase = true) ||
            pkg.contains("innogames.foe", ignoreCase = true)

    private fun isIgnoredOverlayOrSystemPackage(pkg: String, cls: String): Boolean {
        if (cls.contains("Toast", ignoreCase = true)) return true
        val p = pkg.lowercase()
        return p == "android" ||
            p == "com.android.systemui" ||
            p == "com.google.android.gms" ||
            p == "com.google.android.gsf" ||
            p == "com.google.android.play.games" ||
            p.contains("inputmethod") ||
            p.contains("honeyboard") ||
            p.contains("keyboard") ||
            p.contains("gboard") ||
            p.contains("swiftkey") ||
            p.contains("permissioncontroller") ||
            p.contains("gametools") ||
            p == "com.samsung.android.game.gos" ||
            p.contains("gameplugin") ||
            p.contains("perfz") ||
            p.contains("cocktailbarservice") ||
            p.contains("sidegesturepad") ||
            p.contains("smartcapture") ||
            p.contains("aodservice") ||
            p.contains("soundassistant") ||
            p.contains("accessibility")
    }

    private fun isKeyboardVisible(): Boolean {
        return try {
            windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        } catch (_: Throwable) {
            false
        }
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels

        bubbleParams?.let { bp ->
            val bSize = dp(50)
            bp.x = bp.x.coerceIn(0, (screenW - bSize).coerceAtLeast(0))
            bp.y = bp.y.coerceIn(0, (screenH - bSize).coerceAtLeast(0))
            bubbleView?.let { bv ->
                try { windowManager?.updateViewLayout(bv, bp) } catch (_: Throwable) {}
            }
        }

        panelParams?.let { pp ->
            val panelW = dp(380).coerceAtMost((screenW * 0.94f).toInt())
            pp.width = panelW
            pp.x = pp.x.coerceIn(0, (screenW - panelW).coerceAtLeast(0))
            pp.y = pp.y.coerceIn(0, (screenH - dp(120)).coerceAtLeast(0))
            panelRoot?.let { pr ->
                try { windowManager?.updateViewLayout(pr, pp) } catch (_: Throwable) {}
            }
        }

        if (isPanelOpen) renderPanel()
    }

    override fun onDestroy() {
        AndroidBridgeHolder.serviceRunning = false
        AndroidBridgeHolder.onSettingsUpdated = null
        AndroidBridgeHolder.onPreviewRequested = null
        removeOverlayViews()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startAutoScanLoop() {
        serviceScope.launch {
            while (isActive) {
                delay(1350L)
                if (SystemClock.elapsedRealtime() < suppressAutoScanUntilMs) continue
                val s = AndroidHammerBridge.loadSettings()
                if (inActualFoeGame &&
                    s.overlayBubbleEnabled &&
                    s.autoScanEnabled &&
                    Settings.canDrawOverlays(this@FoeOverlayService) &&
                    !isScanning &&
                    !isInjectingFp &&
                    !customPadOpen &&
                    !isKeyboardVisible()
                ) {
                    captureAndAnalyze(forceScan = false, manualTrigger = false)
                }
            }
        }
    }

    private fun syncVisibility() {
        val s = AndroidHammerBridge.loadSettings()
        val shouldShow = s.overlayBubbleEnabled &&
            (inActualFoeGame || manualPreviewActive) &&
            Settings.canDrawOverlays(this)
        if (shouldShow) {
            ensureBubbleAdded()
        } else {
            removeOverlayViews()
        }
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun ensureBubbleAdded() {
        if (bubbleView != null) {
            bubbleView?.visibility = View.VISIBLE
            return
        }
        val wm = windowManager ?: return
        val sizePx = dp(50)
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(96)
        }
        val view = HammerBubbleView(this)
        attachDragAndClick(view, params, onTap = {
            if (isPanelOpen) {
                closePanel(markDismissed = true)
            } else {
                dismissedWindowKey = ""
                openPanel()
                if (inActualFoeGame) {
                    serviceScope.launch { captureAndAnalyze(forceScan = true, manualTrigger = true) }
                }
            }
        })
        try {
            wm.addView(view, params)
            bubbleView = view
            bubbleParams = params
        } catch (_: Throwable) {}
    }

    private fun openPanel() {
        if (!Settings.canDrawOverlays(this)) return
        val wm = windowManager ?: return
        if (panelRoot == null) {
            val screenW = resources.displayMetrics.widthPixels
            val panelW = dp(380).coerceAtMost((screenW * 0.94f).toInt())
            val params = WindowManager.LayoutParams(
                panelW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(66).coerceAtMost((screenW - panelW).coerceAtLeast(0))
                y = dp(16)
            }
            val root = FrameLayout(this)
            try {
                wm.addView(root, params)
                panelRoot = root
                panelParams = params
            } catch (_: Throwable) {
                return
            }
        }
        panelRoot?.visibility = View.VISIBLE
        isPanelOpen = true
        renderPanel()
    }

    private fun closePanel(markDismissed: Boolean) {
        scanEpoch++
        if (markDismissed) {
            dismissedWindowKey = lastWindowKey.ifBlank {
                "${currentBuilding.id}_${targetLevel}_${totalLevelFp}"
            }
            suppressAutoScanUntilMs = SystemClock.elapsedRealtime() + 3500L
        }
        customPadOpen = false
        isPanelOpen = false
        val root = panelRoot
        panelRoot = null
        panelParams = null
        if (root != null) {
            root.visibility = View.GONE
            try {
                windowManager?.removeViewImmediate(root)
            } catch (_: Throwable) {
                try { windowManager?.removeView(root) } catch (_: Throwable) {}
            }
        }
        if (!inActualFoeGame && manualPreviewActive) {
            manualPreviewActive = false
            removeOverlayViews()
        }
    }

    private fun copyTextAndCollapse(label: String, text: String) {
        if (text.isBlank()) return
        closePanel(markDismissed = true)
        AndroidHammerBridge.copyToClipboard(label, text)
    }

    private fun removeOverlayViews() {
        scanEpoch++
        customPadOpen = false
        isPanelOpen = false
        panelRoot?.let {
            it.visibility = View.GONE
            try { windowManager?.removeViewImmediate(it) } catch (_: Throwable) {
                try { windowManager?.removeView(it) } catch (_: Throwable) {}
            }
        }
        panelRoot = null
        panelParams = null
        bubbleView?.let {
            it.visibility = View.GONE
            try { windowManager?.removeViewImmediate(it) } catch (_: Throwable) {
                try { windowManager?.removeView(it) } catch (_: Throwable) {}
            }
        }
        bubbleView = null
        bubbleParams = null
    }

    private fun applyFpAmountToGameOrClipboard(label: String, amount: Int) {
        if (amount <= 0) return
        if (!inActualFoeGame) {
            copyTextAndCollapse(label, amount.toString())
            return
        }
        serviceScope.launch {
            injectFpIntoFoeWindow(label, amount)
        }
    }

    private suspend fun injectFpIntoFoeWindow(label: String, amount: Int) {
        if (isInjectingFp) return
        isInjectingFp = true
        val digits = amount.toString()
        copySilentlyToClipboard(label, digits)
        closePanel(markDismissed = true)

        try {
            delay(95L)

            if (!isEditorReady()) {
                val (screenW, screenH) = resolveDisplaySize()
                val w = screenW.toFloat()
                val h = screenH.toFloat()
                val mW = min(w, 1.531f * h)
                val mLeft = (w - mW) / 2f
                val tapX = mLeft + 0.730f * mW
                val tapY = 0.474f * h

                val tapped = dispatchTapGesture(tapX, tapY, screenW, screenH)
                if (!tapped) {
                    Toast.makeText(this, "Zkopírováno: $digits", Toast.LENGTH_SHORT).show()
                    return
                }
            }

            var editorOpened = false
            for (waitStep in 0 until 16) {
                delay(75L)
                if (isEditorReady() || isKeyboardVisible()) {
                    editorOpened = true
                    break
                }
            }

            if (!editorOpened) {
                Toast.makeText(this, "Zkopírováno: $digits", Toast.LENGTH_SHORT).show()
                return
            }

            // Krátká prodleva, aby hra stihla do otevřeného pole vypsat výchozí "0"
            delay(130L)

            var written = false
            for (round in 0 until 3) {
                if (writeDigitsVerified(digits)) {
                    written = true
                    break
                }
                delay(110L)
            }

            if (!written) {
                Toast.makeText(this, "Připraveno v liště klávesnice: $digits", Toast.LENGTH_SHORT).show()
            }
        } finally {
            suppressAutoScanUntilMs = SystemClock.elapsedRealtime() + 2800L
            delay(150L)
            isInjectingFp = false
        }
    }

    private fun isEditorReady(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val im = try { inputMethod } catch (_: Throwable) { null }
            if (im != null && im.currentInputStarted && im.currentInputConnection != null) {
                return true
            }
        }
        return findEditableNode() != null
    }

    private fun readCurrentEditorText(): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val im = inputMethod
                if (im != null && im.currentInputStarted) {
                    val sur = im.currentInputConnection?.getSurroundingText(32, 32, 0)
                    if (sur != null) {
                        return sur.text.toString().trim()
                    }
                }
            } catch (_: Throwable) {}
        }
        return try {
            findEditableNode()?.text?.toString()?.trim()
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun writeDigitsVerified(digits: String): Boolean {
        // 1. Pokus přes AccessibilityNodeInfo (ACTION_SET_TEXT + záložní ACTION_PASTE)
        val editNode = findEditableNode()
        if (editNode != null) {
            try {
                editNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val setArgs = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, digits)
                }
                val setOk = editNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setArgs)
                delay(70L)
                if (readCurrentEditorText() == digits) {
                    finishEditorInput(editNode)
                    return true
                }

                val curLen = (editNode.text?.length ?: 12).coerceAtLeast(1)
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, curLen)
                }
                editNode.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                val pasteOk = editNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                delay(70L)
                val afterNodeText = readCurrentEditorText()
                if (afterNodeText == digits || (afterNodeText == null && (setOk || pasteOk))) {
                    finishEditorInput(editNode)
                    return true
                }
            } catch (_: Throwable) {}
        }

        // 2. Pokus přes AccessibilityInputConnection (commitText -> paste -> KeyEvent číslice)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val im = try { inputMethod } catch (_: Throwable) { null }
            val ic = if (im != null && im.currentInputStarted) im.currentInputConnection else null
            if (ic != null) {
                try {
                    ic.performContextMenuAction(android.R.id.selectAll)
                    ic.deleteSurroundingText(24, 24)
                    ic.commitText(digits, 1, null)
                    delay(75L)
                    if (readCurrentEditorText() == digits) {
                        ic.performEditorAction(EditorInfo.IME_ACTION_DONE)
                        return true
                    }

                    ic.performContextMenuAction(android.R.id.selectAll)
                    ic.performContextMenuAction(android.R.id.paste)
                    delay(75L)
                    if (readCurrentEditorText() == digits) {
                        ic.performEditorAction(EditorInfo.IME_ACTION_DONE)
                        return true
                    }

                    sendKeyCode(ic, KeyEvent.KEYCODE_MOVE_END)
                    repeat(6) { sendKeyCode(ic, KeyEvent.KEYCODE_DEL) }
                    for (ch in digits) {
                        if (ch in '0'..'9') {
                            sendKeyCode(ic, KeyEvent.KEYCODE_0 + (ch - '0'))
                        }
                    }
                    delay(85L)
                    val afterKeyText = readCurrentEditorText()
                    if (afterKeyText == digits || afterKeyText == null) {
                        ic.performEditorAction(EditorInfo.IME_ACTION_DONE)
                        return true
                    }
                } catch (_: Throwable) {}
            }
        }

        return false
    }

    private fun sendKeyCode(
        ic: android.accessibilityservice.InputMethod.AccessibilityInputConnection,
        keyCode: Int
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val now = SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            ic.sendKeyEvent(KeyEvent(now, now + 10L, KeyEvent.ACTION_UP, keyCode, 0))
        }
    }

    private fun finishEditorInput(node: AccessibilityNodeInfo?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val im = inputMethod
                if (im != null && im.currentInputStarted) {
                    im.currentInputConnection?.performEditorAction(EditorInfo.IME_ACTION_DONE)
                    return
                }
            } catch (_: Throwable) {}
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && node != null) {
            try {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            } catch (_: Throwable) {}
        }
    }

    private fun findEditableNode(): AccessibilityNodeInfo? {
        try {
            val activeRoot = rootInActiveWindow
            if (activeRoot != null && activeRoot.packageName?.toString() != packageName) {
                val focused = activeRoot.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (focused != null && isEditableOrTextField(focused)) {
                    return focused
                }
                findEditableInTree(activeRoot)?.let { return it }
            }

            for (win in windows) {
                if (win.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
                val root = win.root ?: continue
                val winPkg = root.packageName?.toString() ?: ""
                if (winPkg == packageName || winPkg == "com.android.systemui") continue
                val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (focused != null && isEditableOrTextField(focused)) {
                    return focused
                }
                findEditableInTree(root)?.let { return it }
            }
        } catch (_: Throwable) {}
        return null
    }

    private fun isEditableOrTextField(node: AccessibilityNodeInfo): Boolean {
        if (node.isEditable) return true
        val cls = node.className?.toString() ?: return false
        return cls.contains("EditText", ignoreCase = true) ||
            cls.contains("AutoComplete", ignoreCase = true)
    }

    private fun findEditableInTree(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (isEditableOrTextField(node)) {
            return node
        }
        val count = node.childCount
        for (i in 0 until count) {
            val found = findEditableInTree(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun resolveDisplaySize(): Pair<Int, Int> {
        val wm = windowManager
        val realPair: Pair<Int, Int> = if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            if (b.width() > 0 && b.height() > 0) b.width() to b.height()
            else resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels
        } else {
            resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels
        }
        if (lastScreenshotW > 0 &&
            lastScreenshotH > 0 &&
            (lastScreenshotW > lastScreenshotH) == (realPair.first > realPair.second)
        ) {
            return lastScreenshotW to lastScreenshotH
        }
        return realPair
    }

    private suspend fun dispatchTapGesture(
        x: Float,
        y: Float,
        screenW: Int,
        screenH: Int
    ): Boolean = suspendCancellableCoroutine { cont ->
        try {
            val safeX = x.coerceIn(2f, (screenW - 2).coerceAtLeast(4).toFloat())
            val safeY = y.coerceIn(2f, (screenH - 2).coerceAtLeast(4).toFloat())
            val clickPath = Path().apply { moveTo(safeX, safeY) }
            val stroke = GestureDescription.StrokeDescription(clickPath, 0L, 55L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        } catch (_: Throwable) {
            if (cont.isActive) cont.resume(false)
        }
    }

    private fun copySilentlyToClipboard(label: String, text: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (_: Throwable) {}
    }

    private suspend fun captureAndAnalyze(forceScan: Boolean, manualTrigger: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (manualTrigger) {
                Toast.makeText(
                    this,
                    "Automatické čtení obrazovky vyžaduje Android 11 nebo novější",
                    Toast.LENGTH_SHORT
                ).show()
            }
            return
        }
        if (isScanning || isInjectingFp) return
        if (manualTrigger) {
            dismissedWindowKey = ""
        }
        val myEpoch = ++scanEpoch
        isScanning = true

        val restorePanel = manualTrigger && panelRoot?.visibility == View.VISIBLE
        if (restorePanel) {
            panelRoot?.visibility = View.INVISIBLE
            bubbleView?.visibility = View.INVISIBLE
            delay(85L)
        }

        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        if (restorePanel && isPanelOpen) {
                            panelRoot?.visibility = View.VISIBLE
                        }
                        bubbleView?.visibility = View.VISIBLE

                        val softBmp: Bitmap? = try {
                            val hb = screenshot.hardwareBuffer
                            val cs = screenshot.colorSpace
                            val hw = Bitmap.wrapHardwareBuffer(hb, cs)
                            val copy = hw?.copy(Bitmap.Config.ARGB_8888, false)
                            hw?.recycle()
                            hb.close()
                            copy
                        } catch (_: Throwable) {
                            null
                        }
                        if (softBmp == null) {
                            isScanning = false
                            return
                        }
                        lastScreenshotW = softBmp.width
                        lastScreenshotH = softBmp.height
                        serviceScope.launch {
                            val parsed = withContext(Dispatchers.Default) {
                                try {
                                    ScreenOcrParser.parseScreenshot(softBmp, forceScan, currentBuilding)
                                } finally {
                                    softBmp.recycle()
                                }
                            }
                            if (myEpoch == scanEpoch) {
                                if (parsed != null) {
                                    nonGbScreenCount = 0
                                    applyDetectedScreen(parsed, manualTrigger)
                                } else if (!manualTrigger && !isKeyboardVisible() && !isInjectingFp) {
                                    nonGbScreenCount++
                                    if (nonGbScreenCount >= 2) {
                                        lastWindowKey = ""
                                        dismissedWindowKey = ""
                                    }
                                }
                            }
                            isScanning = false
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        if (restorePanel && isPanelOpen) {
                            panelRoot?.visibility = View.VISIBLE
                        }
                        bubbleView?.visibility = View.VISIBLE
                        isScanning = false
                    }
                }
            )
        } catch (_: Throwable) {
            if (restorePanel && isPanelOpen) {
                panelRoot?.visibility = View.VISIBLE
            }
            bubbleView?.visibility = View.VISIBLE
            isScanning = false
        }
    }

    private fun mergeInvestorMultisets(existing: List<Int>, incoming: List<Int>): List<Int> {
        val cleanExisting = existing.filter { it > 0 }
        val cleanIncoming = incoming.filter { it > 0 }
        if (cleanExisting.isEmpty()) return cleanIncoming.sortedDescending()
        if (cleanIncoming.isEmpty()) return cleanExisting.sortedDescending()

        val existingCounts = cleanExisting.groupingBy { it }.eachCount()
        val incomingCounts = cleanIncoming.groupingBy { it }.eachCount()
        val allValues = (existingCounts.keys + incomingCounts.keys).sortedDescending()
        val merged = mutableListOf<Int>()
        for (fp in allValues) {
            val count = max(existingCounts[fp] ?: 0, incomingCounts[fp] ?: 0)
            repeat(count) { merged.add(fp) }
        }
        return merged
    }

    private fun applyDetectedScreen(det: DetectedGbScreen, manualTrigger: Boolean) {
        AndroidHammerBridge.saveLearnedLevelCost(det.building.id, det.targetLevel, det.totalLevelFp)
        val windowKey = "${det.building.id}_${det.targetLevel}_${det.totalLevelFp}"
        val sig = "${windowKey}_${det.currentTotalFp}"

        val nextMergedInvestors: List<Int>
        val nextOwnerFp: Int
        if (sig == lastMergeSignature) {
            val candidateMerged = mergeInvestorMultisets(mergedInvestors, det.visibleInvestorsFp)
            val candidateSum = candidateMerged.sumOf { it.toLong() }
            nextMergedInvestors = if (candidateSum <= det.currentTotalFp.toLong()) {
                candidateMerged
            } else {
                det.visibleInvestorsFp.filter { it > 0 }.sortedDescending()
            }
            val mergedSum = nextMergedInvestors.sumOf { it.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            nextOwnerFp = det.ownerFpVisible ?: (det.currentTotalFp - mergedSum).coerceAtLeast(0)
        } else {
            lastMergeSignature = sig
            nextMergedInvestors = det.visibleInvestorsFp.filter { it > 0 }.sortedDescending()
            val mergedSum = nextMergedInvestors.sumOf { it.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            nextOwnerFp = det.ownerFpVisible ?: (det.currentTotalFp - mergedSum).coerceAtLeast(0)
        }

        val dataChanged = currentBuilding.id != det.building.id ||
            targetLevel != det.targetLevel ||
            forcedTier != det.forcedTier ||
            totalLevelFp != det.totalLevelFp ||
            currentTotalFp != det.currentTotalFp ||
            ownerFp != nextOwnerFp ||
            mergedInvestors != nextMergedInvestors

        lastWindowKey = windowKey
        currentBuilding = det.building
        targetLevel = det.targetLevel
        forcedTier = det.forcedTier
        totalLevelFp = det.totalLevelFp
        currentTotalFp = det.currentTotalFp
        ownerFp = nextOwnerFp
        mergedInvestors = nextMergedInvestors

        when {
            manualTrigger -> if (!isPanelOpen) openPanel() else renderPanel()
            isPanelOpen -> if (dataChanged) renderPanel()
            windowKey != dismissedWindowKey -> openPanel()
        }
    }

    private fun isDarkTheme(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun renderPanel() {
        val root = panelRoot ?: return
        val params = panelParams ?: return
        root.removeAllViews()

        val dark = isDarkTheme()
        val bgColor = if (dark) Color.parseColor("#F5111827") else Color.parseColor("#F8FFFFFF")
        val cardBg = if (dark) Color.parseColor("#FF1E293B") else Color.parseColor("#FFF1F5F9")
        val emptyBoxBg = if (dark) Color.parseColor("#550F172A") else Color.parseColor("#88E2E8F0")
        val subtleBorder = if (dark) Color.parseColor("#FF334155") else Color.parseColor("#FFCBD5E1")
        val textPrimary = if (dark) Color.parseColor("#FFF8FAFC") else Color.parseColor("#FF0F172A")
        val textSecondary = if (dark) Color.parseColor("#FF94A3B8") else Color.parseColor("#FF475569")
        val goldAccent = Color.parseColor("#FFF59E0B")
        val copperAccent = Color.parseColor("#FFD97736")
        val greenSafe = Color.parseColor("#FF10B981")
        val slateBtn = if (dark) Color.parseColor("#FF293548") else Color.parseColor("#FF334155")
        val overpaidBg = if (dark) Color.parseColor("#FF172030") else Color.parseColor("#FFE2E8F0")

        val settings = AndroidHammerBridge.loadSettings()
        val world = settings.activeWorld()
        val activeTier = HammerCalculator.resolveTier(currentBuilding, targetLevel, forcedTier)
        val tierAccent = if (activeTier == PrestigeTier.GOLD) goldAccent else copperAccent
        val placesCount = if (activeTier == PrestigeTier.GOLD) 7 else 5
        ownerEditPlaces.removeAll { it > placesCount }
        if (ownerEditPlaces.isEmpty()) ownerEditPlaces.add(1)

        val myBonus = world.myBonusForTier(activeTier)
        val ownerMap = world.ownerMultMap(activeTier)

        val result = HammerCalculator.calculate(
            building = currentBuilding,
            targetLevel = targetLevel,
            totalLevelFp = totalLevelFp,
            ownerCurrentFp = ownerFp,
            externalInvestorsFp = mergedInvestors,
            forcedTier = activeTier,
            explicitCurrentTotalFp = currentTotalFp,
            globalMultiplier = myBonus,
            perPlaceMultipliers = if (isOwnerMode) ownerMap else emptyMap(),
            myRealMultiplier = myBonus,
            roundUpDeposits = settings.roundUpDeposits
        )

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            background = roundedBg(bgColor, dp(16), tierAccent, dp(1))
        }

        // 1. Horní posuvná lišta s názvem budovy a akcemi
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(this).apply {
            text = "${currentBuilding.nameCs} · úr. $targetLevel (${if (activeTier == PrestigeTier.GOLD) "Zlatá·7" else "Měď·5"})"
            setTextColor(tierAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(titleTv)
        attachDragAndClick(header, params, onTap = null)

        header.addView(smallPillButton(if (activeTier == PrestigeTier.GOLD) "Zlato" else "Měď", cardBg, if (currentBuilding.hasGoldTier) textPrimary else textSecondary) {
            if (currentBuilding.hasGoldTier) {
                forcedTier = if (activeTier == PrestigeTier.GOLD) PrestigeTier.COPPER else PrestigeTier.GOLD
                renderPanel()
            } else {
                Toast.makeText(this, "${currentBuilding.nameCs} má pouze měděné úrovně", Toast.LENGTH_SHORT).show()
            }
        })
        header.addView(spaceW(4))
        header.addView(smallPillButton("🔄", cardBg, textPrimary) {
            serviceScope.launch { captureAndAnalyze(forceScan = true, manualTrigger = true) }
        })
        header.addView(spaceW(4))
        header.addView(smallPillButton("✕", cardBg, textPrimary) { closePanel(markDismissed = true) })
        container.addView(header)

        // 2. Lišta serverů H · B · A · C · D · E · F · G
        val worldScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(5), 0, dp(3))
        }
        val worldRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (w in settings.enabledWorlds()) {
            val isSel = w.code == world.code
            worldRow.addView(smallPillButton(
                if (isSel) "🌍 ${w.code}" else w.code,
                if (isSel) tierAccent else cardBg,
                if (isSel) Color.BLACK else textPrimary
            ) {
                AndroidHammerBridge.saveSettings(settings.copy(activeWorldCode = w.code))
            })
            worldRow.addView(spaceW(4))
        }
        worldRow.addView(TextView(this).apply {
            text = "Můj bonus ${HammerCalculator.formatMultiplier(myBonus)}x"
            setTextColor(tierAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), 0, dp(2), 0)
        })
        worldScroll.addView(worldRow)
        container.addView(worldScroll)

        // 3. Stav úrovně + přepínač Cizí VB / Moje VB
        val subRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }
        subRow.addView(TextView(this).apply {
            text = "${HammerCalculator.formatFp(result.currentTotalFp)}/${HammerCalculator.formatFp(result.totalLevelFp)} · zbývá ${HammerCalculator.formatFp(result.remainingFp)}"
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        subRow.addView(smallPillButton(
            if (isOwnerMode) "👑 Moje VB" else "🔨 Cizí VB",
            if (isOwnerMode) goldAccent else greenSafe,
            if (isOwnerMode) Color.BLACK else Color.WHITE
        ) {
            isOwnerMode = !isOwnerMode
            customPadOpen = false
            renderPanel()
        })
        container.addView(subRow)

        // 4. Rychlá lišta Mého bonusu (v Cizí VB) nebo editor poměrů (v Moje VB)
        val presets = if (activeTier == PrestigeTier.GOLD) settings.goldPresets else settings.copperPresets
        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        if (!isOwnerMode) {
            presetRow.addView(TextView(this).apply {
                text = "Bonus:"
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setPadding(0, 0, dp(5), 0)
            })
            for (p in presets) {
                val sel = abs(p - myBonus) < 0.0005
                presetRow.addView(smallPillButton(
                    HammerCalculator.formatMultiplier(p),
                    if (sel) tierAccent else cardBg,
                    if (sel) Color.BLACK else textPrimary
                ) {
                    val next = settings.updateActiveWorld { w -> w.withMyBonus(activeTier, p) }
                    customPadOpen = false
                    AndroidHammerBridge.saveSettings(next)
                })
                presetRow.addView(spaceW(4))
            }
            val customLabel = "✏️ ${HammerCalculator.formatMultiplier(myBonus)}"
            presetRow.addView(smallPillButton(
                customLabel,
                if (customPadOpen) goldAccent else cardBg,
                if (customPadOpen) Color.BLACK else textPrimary
            ) {
                customPadOpen = !customPadOpen
                if (customPadOpen) customPadText = HammerCalculator.formatMultiplier(myBonus)
                renderPanel()
            })
        } else {
            val targetLabel = ownerEditPlaces.sorted().joinToString(",") { "P$it" }
            presetRow.addView(smallPillButton(
                if (customPadOpen) "✏️ Zavřít ($targetLabel)" else "✏️ Poměry ($targetLabel)",
                if (customPadOpen) tierAccent else cardBg,
                if (customPadOpen) Color.BLACK else textPrimary
            ) {
                customPadOpen = !customPadOpen
                val firstPlace = ownerEditPlaces.minOrNull() ?: 1
                if (customPadOpen) customPadText = HammerCalculator.formatMultiplier(world.ownerMultForPlace(activeTier, firstPlace))
                renderPanel()
            })
            presetRow.addView(spaceW(4))
            for (p in presets) {
                presetRow.addView(smallPillButton(HammerCalculator.formatMultiplier(p), cardBg, textPrimary) {
                    val next = settings.updateActiveWorld { w -> w.withOwnerPlaceMults(activeTier, ownerEditPlaces, p) }
                    AndroidHammerBridge.saveSettings(next)
                })
                presetRow.addView(spaceW(4))
            }
        }
        presetScroll.addView(presetRow)
        container.addView(presetScroll)

        if (customPadOpen) {
            container.addView(buildInlineMultiplierPad(settings, world, activeTier, placesCount, cardBg, textPrimary, tierAccent, slateBtn))
        }

        // Záhlaví sloupců v režimu Cizí VB pro okamžitou čitelnost
        if (!isOwnerMode) {
            val colHead = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(6), dp(6), dp(2))
            }
            colHead.addView(TextView(this).apply {
                text = "Pořadí"
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(dp(74), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            colHead.addView(TextView(this).apply {
                text = "Můj bonus (${HammerCalculator.formatMultiplier(myBonus)}x)"
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            colHead.addView(spaceW(5))
            colHead.addView(TextView(this).apply {
                text = "Jistý podhoz (< bonus)"
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            container.addView(colHead)
        }

        // 5. Seznam pozic P1..P5 / P1..P7
        val maxListH = (resources.displayMetrics.heightPixels * 0.50f).toInt().coerceAtLeast(dp(120))
        val scroll = MaxHeightScrollView(this, maxListH)
        val rowsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, 0)
        }

        for (row in result.positions) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(cardBg, dp(10), Color.TRANSPARENT, 0)
                setPadding(dp(6), dp(5), dp(6), dp(5))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(4)
                }
            }

            if (!isOwnerMode) {
                // Levý sloupec: P1 + základní odměna
                val placeCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(dp(74), LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                placeCol.addView(TextView(this).apply {
                    text = "P${row.place}"
                    setTextColor(textPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    typeface = Typeface.DEFAULT_BOLD
                })
                placeCol.addView(TextView(this).apply {
                    text = "zákl. ${HammerCalculator.formatFp(row.baseReward)}"
                    setTextColor(textSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                })
                line.addView(placeCol)

                // Střední sloupec: Můj bonus (2,0x / 1,43x) pro cech i srovnání
                val bonusView = when {
                    row.chosenDeposit <= 0 -> twoLineActionTile(
                        topText = "0",
                        subText = "—",
                        bgColor = emptyBoxBg,
                        topColor = textSecondary,
                        subColor = textSecondary,
                        strokeColor = subtleBorder,
                        onClick = null
                    )
                    row.isChosenOverpaid -> twoLineActionTile(
                        topText = "Obsazeno",
                        subText = "${HammerCalculator.formatFp(row.existingHolderFp ?: 0)} FP",
                        bgColor = overpaidBg,
                        topColor = textSecondary,
                        subColor = textSecondary,
                        strokeColor = subtleBorder,
                        onClick = null
                    )
                    row.isChosenLockedNow -> twoLineActionTile(
                        topText = "🔒 ${HammerCalculator.formatFp(row.chosenDeposit)}",
                        subText = "jisté (${HammerCalculator.formatMultiplier(myBonus)}x)",
                        bgColor = greenSafe,
                        topColor = Color.WHITE,
                        subColor = Color.parseColor("#E2FFF5"),
                        strokeColor = Color.TRANSPARENT
                    ) {
                        applyFpAmountToGameOrClipboard("P${row.place}", row.chosenDeposit)
                    }
                    else -> {
                        val subInfo = if (row.isChosenExceedsRemaining) {
                            "nad zbývající FP"
                        } else {
                            "chybí ${HammerCalculator.formatFp(row.missingForChosenLock)}"
                        }
                        twoLineActionTile(
                            topText = HammerCalculator.formatFp(row.chosenDeposit),
                            subText = subInfo,
                            bgColor = slateBtn,
                            topColor = Color.WHITE,
                            subColor = Color.parseColor("#CBD5E1"),
                            strokeColor = subtleBorder
                        ) {
                            applyFpAmountToGameOrClipboard("P${row.place}", row.chosenDeposit)
                        }
                    }
                }
                line.addView(bonusView.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })

                line.addView(spaceW(5))

                // Pravý sloupec: Jistý podhoz mimo cech (pouze pokud je zamknutý A nižší než můj bonus)
                val snipeVal = row.validSnipeDeposit
                val snipeProfit = row.validSnipeProfit ?: 0
                val snipeView = if (snipeVal != null) {
                    twoLineActionTile(
                        topText = "⚡ ${HammerCalculator.formatFp(snipeVal)}",
                        subText = "zisk +${HammerCalculator.formatFp(snipeProfit)} FP",
                        bgColor = goldAccent,
                        topColor = Color.BLACK,
                        subColor = Color.parseColor("#3B2500"),
                        strokeColor = Color.TRANSPARENT
                    ) {
                        applyFpAmountToGameOrClipboard("Podhoz P${row.place}", snipeVal)
                    }
                } else {
                    twoLineActionTile(
                        topText = "—",
                        subText = "bez podhozu",
                        bgColor = emptyBoxBg,
                        topColor = textSecondary,
                        subColor = textSecondary,
                        strokeColor = subtleBorder,
                        onClick = null
                    )
                }
                line.addView(snipeView.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
            } else {
                val checked = row.place in selectedThreadPlaces
                line.addView(smallPillButton(if (checked) "☑" else "☐", Color.TRANSPARENT, textPrimary) {
                    if (checked) selectedThreadPlaces.remove(row.place) else selectedThreadPlaces.add(row.place)
                    renderPanel()
                })

                val editingThis = customPadOpen && row.place in ownerEditPlaces
                line.addView(smallPillButton(
                    "P${row.place}·${HammerCalculator.formatMultiplier(row.chosenMultiplier)}",
                    if (editingThis) tierAccent else slateBtn,
                    if (editingThis) Color.BLACK else Color.WHITE
                ) {
                    ownerEditPlaces.clear()
                    ownerEditPlaces.add(row.place)
                    customPadText = HammerCalculator.formatMultiplier(row.chosenMultiplier)
                    customPadOpen = true
                    renderPanel()
                })

                line.addView(TextView(this).apply {
                    text = HammerCalculator.formatFp(row.chosenDeposit)
                    setTextColor(textPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(4), 0, dp(4), 0)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        if (row.chosenDeposit > 0) copyTextAndCollapse("P${row.place}", row.chosenDeposit.toString())
                    }
                })

                val (statusLabel, statusBg, copyAmount) = when {
                    row.isSlotAlreadyTaken -> Triple("✅ ${HammerCalculator.formatFp(row.takenByInvestorFp ?: 0)}", greenSafe, 0)
                    row.canPrimeNow && row.ownerAddNow == 0 -> Triple("🔒 Jisté", greenSafe, 0)
                    row.canPrimeNow -> Triple("+${HammerCalculator.formatFp(row.ownerAddNow)}", copperAccent, row.ownerAddNow)
                    row.ownerStepAfterPrev == 0 -> Triple("Společně", slateBtn, 0)
                    else -> Triple("Po P${row.waitAfterPlace ?: (row.place - 1)} +${HammerCalculator.formatFp(row.ownerStepAfterPrev)}", slateBtn, row.ownerStepAfterPrev)
                }
                line.addView(smallPillButton(statusLabel, statusBg, Color.WHITE) {
                    if (copyAmount > 0) applyFpAmountToGameOrClipboard("Dohodit", copyAmount)
                })
            }
            rowsBox.addView(line)
        }

        if (isOwnerMode) {
            rowsBox.addView(smallPillButton("📋 Zkopírovat výpis do vlákna (${world.code})", goldAccent, Color.BLACK) {
                val msg = HammerCalculator.buildThreadMessage(world.threadPrefix, result, selectedThreadPlaces)
                copyTextAndCollapse("Vlákno", msg)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                }
            })
        }

        scroll.addView(rowsBox)
        container.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(container)
    }

    private fun twoLineActionTile(
        topText: String,
        subText: String,
        bgColor: Int,
        topColor: Int,
        subColor: Int,
        strokeColor: Int,
        onClick: (() -> Unit)?
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(4), dp(6), dp(4))
        background = roundedBg(bgColor, dp(9), strokeColor, if (strokeColor != Color.TRANSPARENT) dp(1) else 0)
        if (onClick != null) {
            setOnClickListener { onClick() }
        }
        addView(TextView(this@FoeOverlayService).apply {
            text = topText
            setTextColor(topColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
        })
        addView(TextView(this@FoeOverlayService).apply {
            text = subText
            setTextColor(subColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            gravity = Gravity.CENTER
            maxLines = 1
        })
    }

    private fun buildInlineMultiplierPad(
        settings: HammerSettings,
        world: FoeWorldProfile,
        tier: PrestigeTier,
        placesCount: Int,
        cardBg: Int,
        textColor: Int,
        accentColor: Int,
        slateBtn: Int
    ): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(cardBg, dp(10), accentColor, dp(1))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(5)
            }
        }

        if (isOwnerMode) {
            val placeBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(4))
            }
            for (p in 1..placesCount) {
                val sel = p in ownerEditPlaces
                placeBar.addView(smallPillButton("P$p", if (sel) accentColor else slateBtn, if (sel) Color.BLACK else Color.WHITE) {
                    if (sel && ownerEditPlaces.size > 1) ownerEditPlaces.remove(p) else ownerEditPlaces.add(p)
                    renderPanel()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(2) }
                })
            }
            placeBar.addView(smallPillButton("P4+", slateBtn, Color.WHITE) {
                ownerEditPlaces.clear()
                ownerEditPlaces.addAll(4..placesCount)
                renderPanel()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(2) }
            })
            placeBar.addView(smallPillButton("Vše", slateBtn, Color.WHITE) {
                ownerEditPlaces.clear()
                ownerEditPlaces.addAll(1..placesCount)
                renderPanel()
            })
            wrap.addView(placeBar)
        }

        val targetDesc = if (isOwnerMode) {
            "Poměr pro ${ownerEditPlaces.sorted().joinToString(",") { "P$it" }} (${world.code}): ${customPadText.ifBlank { "—" }}"
        } else {
            "Můj bonus Cizí VB (${world.code}): ${customPadText.ifBlank { "—" }}"
        }
        wrap.addView(TextView(this).apply {
            text = targetDesc
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
        })

        val keys = listOf(
            listOf("1", "2", "3", "4", "5"),
            listOf("6", "7", "8", "9", "0"),
            listOf(",", "⌫", "C", "OK", "💾+Lišta")
        )
        for (rowKeys in keys) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(3), 0, 0)
            }
            for (k in rowKeys) {
                val isAction = k == "OK" || k == "💾+Lišta"
                val btn = smallPillButton(k, if (isAction) accentColor else slateBtn, if (isAction) Color.BLACK else Color.WHITE) {
                    when (k) {
                        "⌫" -> if (customPadText.isNotEmpty()) { customPadText = customPadText.dropLast(1); renderPanel() }
                        "C" -> { customPadText = ""; renderPanel() }
                        "," -> if (!customPadText.contains(',')) { customPadText += ","; renderPanel() }
                        "OK", "💾+Lišta" -> {
                            val parsed = HammerCalculator.parseMultiplierInput(customPadText)
                            if (parsed != null) {
                                var next = if (isOwnerMode) {
                                    settings.updateActiveWorld { w -> w.withOwnerPlaceMults(tier, ownerEditPlaces, parsed) }
                                } else {
                                    settings.updateActiveWorld { w -> w.withMyBonus(tier, parsed) }
                                }
                                if (k == "💾+Lišta") next = next.withAddedPreset(tier, parsed)
                                customPadOpen = false
                                AndroidHammerBridge.saveSettings(next)
                            }
                        }
                        else -> if (customPadText.length < 6) { customPadText += k; renderPanel() }
                    }
                }
                r.addView(btn.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(3) }
                })
            }
            wrap.addView(r)
        }
        return wrap
    }

    private fun smallPillButton(label: String, bgColor: Int, fgColor: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(5), dp(7), dp(5))
            background = roundedBg(bgColor, dp(8), Color.TRANSPARENT, 0)
            setOnClickListener { onClick() }
        }

    private fun roundedBg(fill: Int, radiusPx: Int, strokeColor: Int, strokeW: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(fill)
            if (strokeW > 0) setStroke(strokeW, strokeColor)
        }

    private fun spaceW(dpVal: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(dpVal), 1)
    }

    private fun attachDragAndClick(target: View, params: WindowManager.LayoutParams, onTap: (() -> Unit)?) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        target.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved) {
                        val dm = resources.displayMetrics
                        val rootToMove = if (target === bubbleView) bubbleView else panelRoot
                        val maxW = (dm.widthPixels - (rootToMove?.width ?: dp(50))).coerceAtLeast(0)
                        val maxH = (dm.heightPixels - (rootToMove?.height ?: dp(50))).coerceAtLeast(0)
                        params.x = (startX + dx).coerceIn(0, maxW)
                        params.y = (startY + dy).coerceIn(0, maxH)
                        if (rootToMove != null) {
                            try { windowManager?.updateViewLayout(rootToMove, params) } catch (_: Throwable) {}
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onTap?.invoke()
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private inner class MaxHeightScrollView(
        context: Context,
        private val maxHeightPx: Int
    ) : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val cappedSpec = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST)
            super.onMeasure(widthMeasureSpec, cappedSpec)
        }
    }

    private inner class HammerBubbleView(context: Context) : View(context) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            color = Color.parseColor("#FFFFCA28")
        }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFC86D2D") }
        private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = (w.coerceAtMost(h) / 2f) - dp(2)

            bgPaint.shader = LinearGradient(0f, 0f, w, h, Color.parseColor("#FF2A1A12"), Color.parseColor("#FF0F172A"), Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, r, bgPaint)
            canvas.drawCircle(cx, cy, r, ringPaint)

            val handle = Path().apply {
                moveTo(w * 0.28f, h * 0.72f)
                lineTo(w * 0.54f, h * 0.46f)
                lineTo(w * 0.61f, h * 0.53f)
                lineTo(w * 0.35f, h * 0.79f)
                close()
            }
            canvas.drawPath(handle, handlePaint)

            headPaint.shader = LinearGradient(w * 0.40f, h * 0.20f, w * 0.78f, h * 0.56f, Color.parseColor("#FFFFF3B0"), Color.parseColor("#FFD97706"), Shader.TileMode.CLAMP)
            val head = Path().apply {
                moveTo(w * 0.42f, h * 0.31f)
                lineTo(w * 0.60f, h * 0.20f)
                lineTo(w * 0.80f, h * 0.40f)
                lineTo(w * 0.69f, h * 0.58f)
                close()
            }
            canvas.drawPath(head, headPaint)
        }
    }
}
