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
import android.provider.Settings
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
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

    private var inSupportedApp = false
    private var inActualFoeGame = false
    private var isPanelOpen = false
    private var isScanning = false
    private var isOwnerMode = false
    private var customPadOpen = false
    private var customPadText = ""

    private var currentBuilding: FoeBuilding = FoeBuildingsCatalog.byId("arc")
    private var targetLevel: Int = 100
    private var forcedTier: PrestigeTier? = null
    private var totalLevelFp: Int = 8670
    private var currentTotalFp: Int = 0
    private var ownerFp: Int = 0
    private var mergedInvestors: List<Int> = emptyList()
    private var lastMergeSignature: String = ""
    private var dismissedSignature: String = ""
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
        syncVisibility()
        startAutoScanLoop()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == "com.android.systemui" ||
            pkg.contains("inputmethod") ||
            pkg.contains("honeyboard") ||
            pkg.contains("keyboard") ||
            pkg.contains("gboard") ||
            pkg.contains("permissioncontroller")
        ) return

        val isFoe = pkg.contains("foeandroid", ignoreCase = true) ||
            pkg.contains("forgeofempires", ignoreCase = true)
        val isSelf = pkg == packageName

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || isFoe) {
            inActualFoeGame = isFoe
            inSupportedApp = isFoe || isSelf
            syncVisibility()
        }
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isPanelOpen) renderPanel()
    }

    override fun onDestroy() {
        AndroidBridgeHolder.serviceRunning = false
        AndroidBridgeHolder.onSettingsUpdated = null
        removeOverlayViews()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startAutoScanLoop() {
        serviceScope.launch {
            while (isActive) {
                delay(1350L)
                val s = AndroidHammerBridge.loadSettings()
                if (inActualFoeGame &&
                    s.overlayBubbleEnabled &&
                    s.autoScanEnabled &&
                    Settings.canDrawOverlays(this@FoeOverlayService) &&
                    !isScanning &&
                    !customPadOpen
                ) {
                    captureAndAnalyze(forceScan = false, manualTrigger = false)
                }
            }
        }
    }

    private fun syncVisibility() {
        val s = AndroidHammerBridge.loadSettings()
        val shouldShow = s.overlayBubbleEnabled &&
            inSupportedApp &&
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
        if (bubbleView != null) return
        val wm = windowManager ?: return
        val sizePx = dp(52)
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(14)
            y = dp(110)
        }
        val view = HammerBubbleView(this)
        attachDragAndClick(view, params, onTap = {
            if (isPanelOpen) {
                closePanel(markDismissed = true)
            } else {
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
            val panelW = dp(356).coerceAtMost((screenW * 0.92f).toInt())
            val params = WindowManager.LayoutParams(
                panelW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(72).coerceAtMost((screenW - panelW).coerceAtLeast(0))
                y = dp(24)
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
        isPanelOpen = true
        renderPanel()
    }

    private fun closePanel(markDismissed: Boolean) {
        if (markDismissed && lastMergeSignature.isNotBlank()) {
            dismissedSignature = lastMergeSignature
        }
        customPadOpen = false
        isPanelOpen = false
        panelRoot?.let {
            try { windowManager?.removeView(it) } catch (_: Throwable) {}
        }
        panelRoot = null
        panelParams = null
    }

    private fun removeOverlayViews() {
        closePanel(markDismissed = false)
        bubbleView?.let {
            try { windowManager?.removeView(it) } catch (_: Throwable) {}
        }
        bubbleView = null
        bubbleParams = null
    }

    private suspend fun captureAndAnalyze(forceScan: Boolean, manualTrigger: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || isScanning) return
        isScanning = true
        val restorePanel = manualTrigger && panelRoot?.visibility == View.VISIBLE
        if (restorePanel) {
            panelRoot?.visibility = View.INVISIBLE
            bubbleView?.visibility = View.INVISIBLE
            delay(85L)
        }

        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    if (restorePanel) {
                        panelRoot?.visibility = View.VISIBLE
                        bubbleView?.visibility = View.VISIBLE
                    }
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
                        if (parsed != null) {
                            applyDetectedScreen(parsed, manualTrigger)
                        }
                        isScanning = false
                    }
                }

                override fun onFailure(errorCode: Int) {
                    if (restorePanel) {
                        panelRoot?.visibility = View.VISIBLE
                        bubbleView?.visibility = View.VISIBLE
                    }
                    isScanning = false
                }
            }
        )
    }

    private fun applyDetectedScreen(det: DetectedGbScreen, manualTrigger: Boolean) {
        AndroidHammerBridge.saveLearnedLevelCost(det.building.id, det.targetLevel, det.totalLevelFp)
        val sig = "${det.building.id}_${det.targetLevel}_${det.totalLevelFp}_${det.currentTotalFp}"
        currentBuilding = det.building
        targetLevel = det.targetLevel
        forcedTier = det.forcedTier
        totalLevelFp = det.totalLevelFp
        currentTotalFp = det.currentTotalFp

        if (sig == lastMergeSignature) {
            if (det.ownerFpVisible != null) ownerFp = det.ownerFpVisible
            val combined = (mergedInvestors + det.visibleInvestorsFp).distinct().sortedDescending()
            mergedInvestors = combined
        } else {
            lastMergeSignature = sig
            mergedInvestors = det.visibleInvestorsFp
            ownerFp = det.ownerFpVisible ?: (det.currentTotalFp - det.visibleInvestorsFp.sum()).coerceAtLeast(0)
        }

        if (manualTrigger || sig != dismissedSignature) {
            if (!isPanelOpen) openPanel() else renderPanel()
        }
    }

    private fun isDarkTheme(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun renderPanel() {
        val root = panelRoot ?: return
        val params = panelParams ?: return
        root.removeAllViews()

        val dark = isDarkTheme()
        val bgColor = if (dark) Color.parseColor("#F2141923") else Color.parseColor("#F5FFFFFF")
        val cardBg = if (dark) Color.parseColor("#FF1E2636") else Color.parseColor("#FFF2F4F8")
        val textPrimary = if (dark) Color.parseColor("#FFF8FAFC") else Color.parseColor("#FF111827")
        val textSecondary = if (dark) Color.parseColor("#FF94A3B8") else Color.parseColor("#FF4B5563")
        val goldAccent = Color.parseColor("#FFF59E0B")
        val copperAccent = Color.parseColor("#FFD97736")
        val greenSafe = Color.parseColor("#FF10B981")

        val settings = AndroidHammerBridge.loadSettings()
        val activeTier = HammerCalculator.resolveTier(currentBuilding, targetLevel, forcedTier)
        val activeMult = if (activeTier == PrestigeTier.GOLD) settings.goldActiveMult else settings.copperActiveMult
        val myBonus = if (activeTier == PrestigeTier.GOLD) settings.myGoldBonusMult else settings.myCopperBonusMult

        val result = HammerCalculator.calculate(
            building = currentBuilding,
            targetLevel = targetLevel,
            totalLevelFp = totalLevelFp,
            ownerCurrentFp = ownerFp,
            externalInvestorsFp = mergedInvestors,
            forcedTier = activeTier,
            explicitCurrentTotalFp = currentTotalFp,
            globalMultiplier = activeMult,
            myRealMultiplier = myBonus,
            roundUpDeposits = settings.roundUpDeposits
        )

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            background = roundedBg(bgColor, dp(16), if (activeTier == PrestigeTier.GOLD) goldAccent else copperAccent, dp(1))
        }

        // 1. Horní lišta (posuvná)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tierLabel = if (activeTier == PrestigeTier.GOLD) "Zlatá · 7 míst" else "Měděná · 5 míst"
        val titleTv = TextView(this).apply {
            text = "${currentBuilding.nameCs} · úr. $targetLevel ($tierLabel)"
            setTextColor(if (activeTier == PrestigeTier.GOLD) goldAccent else copperAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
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

        // 2. Stav úrovně + přepínač Cizí / Moje
        val subRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        subRow.addView(TextView(this).apply {
            text = "${HammerCalculator.formatFp(result.currentTotalFp)} / ${HammerCalculator.formatFp(result.totalLevelFp)} (zbývá ${HammerCalculator.formatFp(result.remainingFp)})"
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        subRow.addView(smallPillButton(if (isOwnerMode) "👑 Moje VB" else "🔨 Cizí VB", if (isOwnerMode) goldAccent else greenSafe, Color.WHITE) {
            isOwnerMode = !isOwnerMode
            renderPanel()
        })
        container.addView(subRow)

        // 3. Lišta koeficientů pro Měděnou / Zlatou
        val presets = if (activeTier == PrestigeTier.GOLD) settings.goldPresets else settings.copperPresets
        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in presets) {
            val selected = abs(p - activeMult) < 0.0005
            presetRow.addView(smallPillButton(
                HammerCalculator.formatMultiplier(p),
                if (selected) (if (activeTier == PrestigeTier.GOLD) goldAccent else copperAccent) else cardBg,
                if (selected) Color.BLACK else textPrimary
            ) {
                val updated = if (activeTier == PrestigeTier.GOLD) {
                    settings.copy(goldActiveMult = p)
                } else {
                    settings.copy(copperActiveMult = p)
                }
                customPadOpen = false
                AndroidHammerBridge.saveSettings(updated)
            })
            presetRow.addView(spaceW(4))
        }
        val isCustomActive = presets.none { abs(it - activeMult) < 0.0005 }
        val customLabel = if (isCustomActive) "✏️ ${HammerCalculator.formatMultiplier(activeMult)}" else "✏️ Vlastní"
        presetRow.addView(smallPillButton(customLabel, if (customPadOpen || isCustomActive) goldAccent else cardBg, if (customPadOpen || isCustomActive) Color.BLACK else textPrimary) {
            customPadOpen = !customPadOpen
            if (customPadOpen) customPadText = HammerCalculator.formatMultiplier(activeMult)
            renderPanel()
        })
        presetScroll.addView(presetRow)
        container.addView(presetScroll)

        // Volitelná mini-klávesnice pro vlastní násobitel (bez zakrytí hry systémovou klávesnicí)
        if (customPadOpen) {
            container.addView(buildInlineMultiplierPad(settings, activeTier, cardBg, textPrimary, goldAccent))
        }

        // 4. Tabulka pozic P1..P5 / P1..P7
        val maxListH = (resources.displayMetrics.heightPixels * 0.52f).toInt().coerceAtLeast(dp(120))
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val rowsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, 0)
        }

        for (row in result.positions) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(cardBg, dp(10), Color.TRANSPARENT, 0)
                setPadding(dp(8), dp(5), dp(8), dp(5))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(4)
                }
            }

            if (!isOwnerMode) {
                line.addView(TextView(this).apply {
                    text = "P${row.place}\nzákl. ${HammerCalculator.formatFp(row.baseReward)}"
                    setTextColor(textPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(dp(74), LinearLayout.LayoutParams.WRAP_CONTENT)
                })

                val lockTag = when {
                    row.chosenDeposit <= 0 -> "0"
                    row.existingHolderFp != null && row.existingHolderFp >= row.chosenDeposit -> "⛔ ${row.existingHolderFp}"
                    row.isChosenLockedNow -> "🔒 Jisté"
                    else -> "⚠️ -${HammerCalculator.formatFp(row.missingForChosenLock)}"
                }
                val nahozBtn = smallPillButton(
                    "${HammerCalculator.formatFp(row.chosenDeposit)} ($lockTag)",
                    if (row.isChosenLockedNow) greenSafe else Color.parseColor("#FF334155"),
                    Color.WHITE
                ) {
                    if (row.chosenDeposit > 0) AndroidHammerBridge.copyToClipboard("P${row.place}", row.chosenDeposit.toString())
                }
                line.addView(nahozBtn.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                line.addView(spaceW(4))

                val snipeText = if (row.minSnipeDeposit != null) {
                    val diff = row.profitAtSnipe ?: 0
                    val sign = if (diff >= 0) "+$diff" else "$diff"
                    "⚡ ${HammerCalculator.formatFp(row.minSnipeDeposit)} ($sign)"
                } else {
                    "⚡ Nelze"
                }
                val snipeBg = if ((row.profitAtSnipe ?: -1) >= 0 && row.minSnipeDeposit != null) copperAccent else Color.parseColor("#FF475569")
                line.addView(smallPillButton(snipeText, snipeBg, Color.WHITE) {
                    row.minSnipeDeposit?.let { AndroidHammerBridge.copyToClipboard("Podhoz P${row.place}", it.toString()) }
                })
            } else {
                val checked = row.place in selectedThreadPlaces
                line.addView(smallPillButton(if (checked) "☑ P${row.place}" else "☐ P${row.place}", Color.TRANSPARENT, textPrimary) {
                    if (checked) selectedThreadPlaces.remove(row.place) else selectedThreadPlaces.add(row.place)
                    renderPanel()
                })
                line.addView(TextView(this).apply {
                    text = "Nához: ${HammerCalculator.formatFp(row.chosenDeposit)}"
                    setTextColor(textPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setPadding(dp(6), 0, dp(6), 0)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        if (row.chosenDeposit > 0) AndroidHammerBridge.copyToClipboard("P${row.place}", row.chosenDeposit.toString())
                    }
                })
                val addLabel = if (row.ownerAddNow == 0) "🔒 Zajištěno" else "Dohodit +${HammerCalculator.formatFp(row.ownerAddNow)}"
                line.addView(smallPillButton(addLabel, if (row.ownerAddNow == 0) greenSafe else copperAccent, Color.WHITE) {
                    if (row.ownerAddNow > 0) AndroidHammerBridge.copyToClipboard("Dohodit", row.ownerAddNow.toString())
                })
            }
            rowsBox.addView(line)
        }

        if (isOwnerMode) {
            rowsBox.addView(smallPillButton("📋 Zkopírovat výpis do vlákna", goldAccent, Color.BLACK) {
                val msg = HammerCalculator.buildThreadMessage(settings.threadPrefix, result, selectedThreadPlaces)
                AndroidHammerBridge.copyToClipboard("Vlákno", msg)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                }
            })
        }

        scroll.addView(rowsBox)
        container.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            height = LinearLayout.LayoutParams.WRAP_CONTENT
        })
        scroll.post {
            if (scroll.height > maxListH) {
                scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxListH)
            }
        }

        root.addView(container)
    }

    private fun buildInlineMultiplierPad(
        settings: HammerSettings,
        tier: PrestigeTier,
        cardBg: Int,
        textColor: Int,
        accentColor: Int
    ): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(cardBg, dp(10), accentColor, dp(1))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(5)
            }
        }
        wrap.addView(TextView(this).apply {
            text = "Koeficient náhozu: ${customPadText.ifBlank { "—" }}"
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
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
                val btn = smallPillButton(k, if (k == "OK" || k == "💾+Lišta") accentColor else Color.parseColor("#FF334155"), if (k == "OK" || k == "💾+Lišta") Color.BLACK else Color.WHITE) {
                    when (k) {
                        "⌫" -> if (customPadText.isNotEmpty()) { customPadText = customPadText.dropLast(1); renderPanel() }
                        "C" -> { customPadText = ""; renderPanel() }
                        "," -> if (!customPadText.contains(',')) { customPadText += ","; renderPanel() }
                        "OK", "💾+Lišta" -> {
                            val parsed = HammerCalculator.parseMultiplierInput(customPadText)
                            if (parsed != null) {
                                val saveList = k == "💾+Lišta"
                                val next = if (tier == PrestigeTier.GOLD) {
                                    val list = if (saveList && settings.goldPresets.none { abs(it - parsed) < 0.0005 }) settings.goldPresets + parsed else settings.goldPresets
                                    settings.copy(goldActiveMult = parsed, goldPresets = list)
                                } else {
                                    val list = if (saveList && settings.copperPresets.none { abs(it - parsed) < 0.0005 }) settings.copperPresets + parsed else settings.copperPresets
                                    settings.copy(copperActiveMult = parsed, copperPresets = list)
                                }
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(5), dp(8), dp(5))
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
                        params.x = startX + dx
                        params.y = startY + dy
                        val rootToMove = if (target === bubbleView) bubbleView else panelRoot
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
