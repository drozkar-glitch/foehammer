package cz.mares.foehammer

data class HammerSettings(
    val copperActiveMult: Double = 1.9,
    val goldActiveMult: Double = 1.43,
    val myCopperBonusMult: Double = 1.9,
    val myGoldBonusMult: Double = 1.2,
    val copperPresets: List<Double> = listOf(1.9, 1.92, 1.85, 1.5, 1.2, 1.0),
    val goldPresets: List<Double> = listOf(1.5, 1.43, 1.2, 1.1, 1.0, 0.9),
    val roundUpDeposits: Boolean = true,
    val autoScanEnabled: Boolean = true,
    val overlayBubbleEnabled: Boolean = true,
    val threadPrefix: String = ""
)

data class OverlayStatus(
    val isAndroid: Boolean,
    val canDrawOverlays: Boolean,
    val isAccessibilityEnabled: Boolean
)

interface PlatformHammerBridge {
    fun getOverlayStatus(): OverlayStatus
    fun openOverlayPermissionSettings()
    fun openAccessibilitySettings()
    fun triggerOverlayRefresh()
    fun loadSettings(): HammerSettings
    fun saveSettings(settings: HammerSettings)
    fun loadLearnedLevelCost(buildingId: String, level: Int): Int?
    fun saveLearnedLevelCost(buildingId: String, level: Int, totalFp: Int)
    fun copyToClipboard(label: String, text: String)
}

expect fun getPlatformHammerBridge(): PlatformHammerBridge
