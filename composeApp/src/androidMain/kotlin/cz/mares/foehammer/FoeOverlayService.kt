package cz.mares.foehammer

import android.accessibilityservice.AccessibilityService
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
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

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
    private var isOwnerMode = false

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
            val panelW = dp(364).coerceAtMost((screenW * 0.94f).toInt())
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
            val panelW = dp(364).coerceAtMost((screenW * 0.94f).toInt())
            val params = WindowManager.LayoutParams(
                panelW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(66).coerceAtMost((screenW - panelW).coerceAtLeast(0))
                y = dp(18)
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
            suppressAutoScanUntilMs = SystemClock.elapsedRealtime() + 2200L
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

    private fun copyAndCollapse(label: String, text: String) {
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

    private suspend fun captureAndAnalyze(forceScan: Boolean, manualTrigger: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || isScanning) return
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
                                } else if (!manualTrigger && !isKeyboardVisible()) {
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

    private fun applyDetectedScreen(det: DetectedGbScreen, manualTrigger: Boolean) {
        AndroidHammerBridge.saveLearnedLevelCost(det.building.id, det.targetLevel, det.totalLevelFp)
        val windowKey = "${det.building.id}_${det.targetLevel}_${det.totalLevelFp}"
        val sig = "${windowKey}_${det.currentTotalFp}"

        lastWindowKey = windowKey
        currentBuilding = det.building
        targetLevel = det.targetLevel
        forcedTier = det.forcedTier
        totalLevelFp = det.totalLevelFp
        currentTotalFp = det.currentTotalFp

        if (sig == lastMergeSignature) {
            if (det.ownerFpVisible != null) ownerFp = det.ownerFpVisible
            mergedInvestors = (mergedInvestors + det.visibleInvestorsFp).distinct().sortedDescending()
        } else {
            lastMergeSignature = sig
            mergedInvestors = det.visibleInvestorsFp
            ownerFp = det.ownerFpVisible ?: (det.currentTotalFp - det.visibleInvestorsFp.sum()).coerceAtLeast(0)
        }

        when {
            manualTrigger -> if (!isPanelOpen) openPanel() else renderPanel()
            isPanelOpen -> renderPanel()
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
        val bgColor = if (dark) Color.parseColor("#F4121824") else Color.parseColor("#F7FFFFFF")
        val cardBg = if (dark) Color.parseColor("#FF1E2738") else Color.parseColor("#FFEFF3F8")
        val textPrimary = if (dark) Color.parseColor("#FFF8FAFC") else Color.parseColor("#FF0F172A")
        val textSecondary = if (dark) Color.parseColor("#FF94A3B8") else Color.parseColor("#FF475569")
        val goldAccent = Color.parseColor("#FFF59E0B")
        val copperAccent = Color.parseColor("#FFD97736")
        val greenSafe = Color.parseColor("#FF10B981")
        val slateBtn = Color.parseColor("#FF334155")

        val settings = AndroidHammerBridge.loadSettings()
        val world = settings.activeWorld()
        val activeTier = HammerCalculator.resolveTier(currentBuilding, targetLevel, forcedTier)
        val tierAccent = if (activeTier == PrestigeTier.GOLD) goldAccent else copperAccent
        val placesCount = if (activeTier == PrestigeTier.GOLD) 7 else 5
        ownerEditPlaces.removeAll { it > placesCount }
        if (ownerEditPlaces.isEmpty()) ownerEditPlaces.add(1)

        val foreignMult = if (activeTier == PrestigeTier.GOLD) world.foreignGoldMult else world.foreignCopperMult
        val myBonus = if (activeTier == PrestigeTier.GOLD) world.myGoldBonusMult else world.myCopperBonusMult
        val ownerMap = world.ownerMultMap(activeTier)

        val result = HammerCalculator.calculate(
            building = currentBuilding,
            targetLevel = targetLevel,
            totalLevelFp = totalLevelFp,
            ownerCurrentFp = ownerFp,
            externalInvestorsFp = mergedInvestors,
            forcedTier = activeTier,
            explicitCurrentTotalFp = currentTotalFp,
            globalMultiplier = foreignMult,
            perPlaceMultipliers = if (isOwnerMode) ownerMap else emptyMap(),
            myRealMultiplier = myBonus,
            roundUpDeposits = settings.roundUpDeposits
        )

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            background = roundedBg(bgColor, dp(16), tierAccent, dp(1))
        }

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

        header.addView(smallPillButton(if (activeTier == PrestigeTier.GOLD) "Zlato" else "Měď", cardBg, textPrimary) {
            forcedTier = if (activeTier == PrestigeTier.GOLD) PrestigeTier.COPPER else PrestigeTier.GOLD
            renderPanel()
        })
        header.addView(spaceW(4))
        header.addView(smallPillButton("🔄", cardBg, textPrimary) {
            serviceScope.launch { captureAndAnalyze(forceScan = true, manualTrigger = true) }
        })
        header.addView(spaceW(4))
        header.addView(smallPillButton("✕", cardBg, textPrimary) { closePanel(markDismissed = true) })
        container.addView(header)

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
            text = "bonus ${HammerCalculator.formatMultiplier(myBonus)}x"
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(dp(4), 0, dp(2), 0)
        })
        worldScroll.addView(worldRow)
        container.addView(worldScroll)

        val subRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }
        subRow.addView(TextView(this).apply {
            text = "${HammerCalculator.formatFp(result.currentTotalFp)}/${HammerCalculator.formatFp(result.totalLevelFp)} (zbývá ${HammerCalculator.formatFp(result.remainingFp)})"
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

        val presets = if (activeTier == PrestigeTier.GOLD) settings.goldPresets else settings.copperPresets
        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        if (!isOwnerMode) {
            for (p in presets) {
                val sel = abs(p - foreignMult) < 0.0005
                presetRow.addView(smallPillButton(
                    HammerCalculator.formatMultiplier(p),
                    if (sel) tierAccent else cardBg,
                    if (sel) Color.BLACK else textPrimary
                ) {
                    val next = settings.updateActiveWorld { w ->
                        if (activeTier == PrestigeTier.GOLD) w.copy(foreignGoldMult = p) else w.copy(foreignCopperMult = p)
                    }
                    customPadOpen = false
                    AndroidHammerBridge.saveSettings(next)
                })
                presetRow.addView(spaceW(4))
            }
            val customLabel = "✏️ ${HammerCalculator.formatMultiplier(foreignMult)}"
            presetRow.addView(smallPillButton(customLabel, if (customPadOpen) goldAccent else cardBg, if (customPadOpen) Color.BLACK else textPrimary) {
                customPadOpen = !customPadOpen
                if (customPadOpen) customPadText = HammerCalculator.formatMultiplier(foreignMult)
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

        val maxListH = (resources.displayMetrics.heightPixels * 0.48f).toInt().coerceAtLeast(dp(115))
        val scroll = ScrollView(this)
        val rowsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, 0)
        }

        for (row in result.positions) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(cardBg, dp(10), Color.TRANSPARENT, 0)
                setPadding(dp(7), dp(5), dp(7), dp(5))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(4)
                }
            }

            if (!isOwnerMode) {
                line.addView(TextView(this).apply {
                    text = "P${row.place} (${HammerCalculator.formatFp(row.baseReward)})"
                    setTextColor(textPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(dp(78), LinearLayout.LayoutParams.WRAP_CONTENT)
                })

                val lockTag = when {
                    row.chosenDeposit <= 0 -> "0"
                    row.existingHolderFp != null && row.existingHolderFp >= row.chosenDeposit -> "⛔ ${row.existingHolderFp}"
                    row.isChosenLockedNow -> "🔒"
                    else -> "⚠️-${HammerCalculator.formatFp(row.missingForChosenLock)}"
                }
                line.addView(smallPillButton(
                    "${HammerCalculator.formatFp(row.chosenDeposit)} $lockTag",
                    if (row.isChosenLockedNow) greenSafe else slateBtn,
                    Color.WHITE
                ) {
                    if (row.chosenDeposit > 0) copyAndCollapse("P${row.place}", row.chosenDeposit.toString())
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                line.addView(spaceW(4))

                val snipeText = if (row.minSnipeDeposit != null) {
                    val diff = row.profitAtSnipe ?: 0
                    val s = if (diff >= 0) "+$diff" else "$diff"
                    "⚡${HammerCalculator.formatFp(row.minSnipeDeposit)} ($s)"
                } else {
                    "⚡Nelze"
                }
                val snipeBg = if ((row.profitAtSnipe ?: -1) >= 0 && row.minSnipeDeposit != null) copperAccent else Color.parseColor("#FF475569")
                line.addView(smallPillButton(snipeText, snipeBg, Color.WHITE) {
                    row.minSnipeDeposit?.let { copyAndCollapse("Podhoz P${row.place}", it.toString()) }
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
                        if (row.chosenDeposit > 0) copyAndCollapse("P${row.place}", row.chosenDeposit.toString())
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
                    if (copyAmount > 0) copyAndCollapse("Dohodit", copyAmount.toString())
                })
            }
            rowsBox.addView(line)
        }

        if (isOwnerMode) {
            rowsBox.addView(smallPillButton("📋 Zkopírovat výpis do vlákna (${world.code})", goldAccent, Color.BLACK) {
                val msg = HammerCalculator.buildThreadMessage(world.threadPrefix, result, selectedThreadPlaces)
                copyAndCollapse("Vlákno", msg)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                }
            })
        }

        scroll.addView(rowsBox)
        container.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        scroll.post {
            if (scroll.height > maxListH) {
                scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxListH)
            }
        }

        root.addView(container)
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
            "Koeficient Cizí VB (${world.code}): ${customPadText.ifBlank { "—" }}"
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
                                    settings.updateActiveWorld { w ->
                                        if (tier == PrestigeTier.GOLD) w.copy(foreignGoldMult = parsed) else w.copy(foreignCopperMult = parsed)
                                    }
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
