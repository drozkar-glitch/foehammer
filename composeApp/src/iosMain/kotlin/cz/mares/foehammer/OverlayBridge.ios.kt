package cz.mares.foehammer

import platform.Foundation.NSUserDefaults
import platform.UIKit.UIPasteboard

private object IosHammerBridge : PlatformHammerBridge {
    private val defaults = NSUserDefaults.standardUserDefaults

    override fun getOverlayStatus(): OverlayStatus = OverlayStatus(
        isAndroid = false,
        canDrawOverlays = false,
        isAccessibilityEnabled = false
    )

    override fun openOverlayPermissionSettings() {}
    override fun openAccessibilitySettings() {}
    override fun triggerOverlayRefresh() {}

    override fun loadSettings(): HammerSettings {
        val copperActive = defaults.stringForKey("copperActiveMult")?.toDoubleOrNull() ?: 1.9
        val goldActive = defaults.stringForKey("goldActiveMult")?.toDoubleOrNull() ?: 1.43
        val myCopper = defaults.stringForKey("myCopperBonusMult")?.toDoubleOrNull() ?: 1.9
        val myGold = defaults.stringForKey("myGoldBonusMult")?.toDoubleOrNull() ?: 1.2
        val copperRaw = defaults.stringForKey("copperPresets")
        val goldRaw = defaults.stringForKey("goldPresets")
        val roundUp = defaults.stringForKey("roundUpDeposits")?.toBooleanStrictOrNull() ?: true
        val prefix = defaults.stringForKey("threadPrefix") ?: ""
        return HammerSettings(
            copperActiveMult = copperActive,
            goldActiveMult = goldActive,
            myCopperBonusMult = myCopper,
            myGoldBonusMult = myGold,
            copperPresets = parsePresets(copperRaw, listOf(1.9, 1.92, 1.85, 1.5, 1.2, 1.0)),
            goldPresets = parsePresets(goldRaw, listOf(1.5, 1.43, 1.2, 1.1, 1.0, 0.9)),
            roundUpDeposits = roundUp,
            autoScanEnabled = false,
            overlayBubbleEnabled = false,
            threadPrefix = prefix
        )
    }

    override fun saveSettings(settings: HammerSettings) {
        defaults.setObject(settings.copperActiveMult.toString(), forKey = "copperActiveMult")
        defaults.setObject(settings.goldActiveMult.toString(), forKey = "goldActiveMult")
        defaults.setObject(settings.myCopperBonusMult.toString(), forKey = "myCopperBonusMult")
        defaults.setObject(settings.myGoldBonusMult.toString(), forKey = "myGoldBonusMult")
        defaults.setObject(settings.copperPresets.joinToString(";"), forKey = "copperPresets")
        defaults.setObject(settings.goldPresets.joinToString(";"), forKey = "goldPresets")
        defaults.setObject(settings.roundUpDeposits.toString(), forKey = "roundUpDeposits")
        defaults.setObject(settings.threadPrefix, forKey = "threadPrefix")
    }

    override fun loadLearnedLevelCost(buildingId: String, level: Int): Int? =
        defaults.stringForKey("cost_${buildingId}_$level")?.toIntOrNull()?.takeIf { it > 0 }

    override fun saveLearnedLevelCost(buildingId: String, level: Int, totalFp: Int) {
        if (totalFp > 0) {
            defaults.setObject(totalFp.toString(), forKey = "cost_${buildingId}_$level")
        }
    }

    override fun copyToClipboard(label: String, text: String) {
        UIPasteboard.generalPasteboard.string = text
    }

    private fun parsePresets(raw: String?, fallback: List<Double>): List<Double> {
        if (raw.isNullOrBlank()) return fallback
        val parsed = raw.split(';').mapNotNull { it.toDoubleOrNull() }.filter { it in 0.05..5.0 }
        return parsed.ifEmpty { fallback }
    }
}

actual fun getPlatformHammerBridge(): PlatformHammerBridge = IosHammerBridge
