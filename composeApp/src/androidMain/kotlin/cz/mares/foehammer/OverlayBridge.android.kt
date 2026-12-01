package cz.mares.foehammer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

object AndroidBridgeHolder {
    @Volatile
    var appContext: Context? = null

    @Volatile
    var serviceRunning: Boolean = false

    @Volatile
    var onSettingsUpdated: (() -> Unit)? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }
}

object AndroidHammerBridge : PlatformHammerBridge {
    private const val PREFS_NAME = "foe_hammer_prefs"

    private fun prefs() = AndroidBridgeHolder.appContext
        ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getOverlayStatus(): OverlayStatus {
        val ctx = AndroidBridgeHolder.appContext
            ?: return OverlayStatus(isAndroid = true, canDrawOverlays = false, isAccessibilityEnabled = false)
        val canDraw = Settings.canDrawOverlays(ctx)
        val enabledServices = Settings.Secure.getString(
            ctx.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        val pkg = ctx.packageName
        val accEnabled = AndroidBridgeHolder.serviceRunning ||
            enabledServices.contains("$pkg/$pkg.FoeOverlayService") ||
            enabledServices.contains("$pkg/.FoeOverlayService")
        return OverlayStatus(
            isAndroid = true,
            canDrawOverlays = canDraw,
            isAccessibilityEnabled = accEnabled
        )
    }

    override fun openOverlayPermissionSettings() {
        val ctx = AndroidBridgeHolder.appContext ?: return
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } catch (_: Throwable) {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {}
        }
    }

    override fun openAccessibilitySettings() {
        val ctx = AndroidBridgeHolder.appContext ?: return
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Throwable) {}
    }

    override fun triggerOverlayRefresh() {
        AndroidBridgeHolder.onSettingsUpdated?.invoke()
    }

    override fun loadSettings(): HammerSettings {
        val p = prefs() ?: return HammerSettings()
        return HammerSettings(
            copperActiveMult = p.getString("copperActiveMult", null)?.toDoubleOrNull() ?: 1.9,
            goldActiveMult = p.getString("goldActiveMult", null)?.toDoubleOrNull() ?: 1.43,
            myCopperBonusMult = p.getString("myCopperBonusMult", null)?.toDoubleOrNull() ?: 1.9,
            myGoldBonusMult = p.getString("myGoldBonusMult", null)?.toDoubleOrNull() ?: 1.2,
            copperPresets = parsePresets(
                p.getString("copperPresets", null),
                listOf(1.9, 1.92, 1.85, 1.5, 1.2, 1.0)
            ),
            goldPresets = parsePresets(
                p.getString("goldPresets", null),
                listOf(1.5, 1.43, 1.2, 1.1, 1.0, 0.9)
            ),
            roundUpDeposits = p.getBoolean("roundUpDeposits", true),
            autoScanEnabled = p.getBoolean("autoScanEnabled", true),
            overlayBubbleEnabled = p.getBoolean("overlayBubbleEnabled", true),
            threadPrefix = p.getString("threadPrefix", "") ?: ""
        )
    }

    override fun saveSettings(settings: HammerSettings) {
        val p = prefs() ?: return
        p.edit()
            .putString("copperActiveMult", settings.copperActiveMult.toString())
            .putString("goldActiveMult", settings.goldActiveMult.toString())
            .putString("myCopperBonusMult", settings.myCopperBonusMult.toString())
            .putString("myGoldBonusMult", settings.myGoldBonusMult.toString())
            .putString("copperPresets", settings.copperPresets.joinToString(";"))
            .putString("goldPresets", settings.goldPresets.joinToString(";"))
            .putBoolean("roundUpDeposits", settings.roundUpDeposits)
            .putBoolean("autoScanEnabled", settings.autoScanEnabled)
            .putBoolean("overlayBubbleEnabled", settings.overlayBubbleEnabled)
            .putString("threadPrefix", settings.threadPrefix)
            .apply()
        AndroidBridgeHolder.onSettingsUpdated?.invoke()
    }

    override fun loadLearnedLevelCost(buildingId: String, level: Int): Int? {
        val v = prefs()?.getInt("cost_${buildingId}_$level", 0) ?: 0
        return v.takeIf { it > 0 }
    }

    override fun saveLearnedLevelCost(buildingId: String, level: Int, totalFp: Int) {
        if (totalFp > 0) {
            prefs()?.edit()?.putInt("cost_${buildingId}_$level", totalFp)?.apply()
        }
    }

    override fun copyToClipboard(label: String, text: String) {
        val ctx = AndroidBridgeHolder.appContext ?: return
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(ctx, "Zkopírováno: $text", Toast.LENGTH_SHORT).show()
    }

    private fun parsePresets(raw: String?, fallback: List<Double>): List<Double> {
        if (raw.isNullOrBlank()) return fallback
        val parsed = raw.split(';').mapNotNull { it.toDoubleOrNull() }.filter { it in 0.05..5.0 }
        return parsed.ifEmpty { fallback }
    }
}

actual fun getPlatformHammerBridge(): PlatformHammerBridge = AndroidHammerBridge
