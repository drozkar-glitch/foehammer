package cz.mares.foehammer

import platform.Foundation.NSUserDefaults
import platform.UIKit.UIPasteboard

private object IosHammerBridge : PlatformHammerBridge {
    private val defaults = NSUserDefaults.standardUserDefaults
    private const val SETTINGS_KEY = "foe_hammer_settings_v2"

    override fun getOverlayStatus(): OverlayStatus = OverlayStatus(
        isAndroid = false,
        canDrawOverlays = false,
        isAccessibilityEnabled = false
    )

    override fun openOverlayPermissionSettings() {}
    override fun openAccessibilitySettings() {}
    override fun showOverlayPreview() {}
    override fun triggerOverlayRefresh() {}

    override fun loadSettings(): HammerSettings =
        HammerSettingsCodec.decode(defaults.stringForKey(SETTINGS_KEY))

    override fun saveSettings(settings: HammerSettings) {
        defaults.setObject(HammerSettingsCodec.encode(settings), forKey = SETTINGS_KEY)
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
}

actual fun getPlatformHammerBridge(): PlatformHammerBridge = IosHammerBridge
