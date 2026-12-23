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

    @Volatile
    var onPreviewRequested: (() -> Unit)? = null

    @Volatile
    var onExternalStateChanged: (() -> Unit)? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun notifyAppStateChanged() {
        onExternalStateChanged?.invoke()
    }
}

object AndroidHammerBridge : PlatformHammerBridge {
    private const val PREFS_NAME = "foe_hammer_prefs"
    private const val SETTINGS_KEY = "foe_hammer_settings_v2"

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

    override fun showOverlayPreview() {
        val ctx = AndroidBridgeHolder.appContext ?: return
        if (!Settings.canDrawOverlays(ctx)) {
            Toast.makeText(ctx, "Nejprve povol Zobrazit nad hrou", Toast.LENGTH_SHORT).show()
            return
        }
        if (!getOverlayStatus().isAccessibilityEnabled) {
            Toast.makeText(ctx, "Nejprve zapni službu v Usnadnění", Toast.LENGTH_SHORT).show()
            return
        }
        AndroidBridgeHolder.onPreviewRequested?.invoke()
    }

    override fun triggerOverlayRefresh() {
        AndroidBridgeHolder.onSettingsUpdated?.invoke()
        AndroidBridgeHolder.notifyAppStateChanged()
    }

    override fun loadSettings(): HammerSettings {
        val raw = prefs()?.getString(SETTINGS_KEY, null)
        return HammerSettingsCodec.decode(raw)
    }

    override fun saveSettings(settings: HammerSettings) {
        prefs()?.edit()?.putString(SETTINGS_KEY, HammerSettingsCodec.encode(settings))?.apply()
        AndroidBridgeHolder.onSettingsUpdated?.invoke()
        AndroidBridgeHolder.notifyAppStateChanged()
    }

    override fun loadLearnedLevelCost(buildingId: String, level: Int): Int? {
        val v = prefs()?.getInt("cost_${buildingId}_$level", 0) ?: 0
        return v.takeIf { it > 0 }
    }

    override fun saveLearnedLevelCost(buildingId: String, level: Int, totalFp: Int) {
        if (totalFp > 0) {
            val p = prefs() ?: return
            val key = "cost_${buildingId}_$level"
            if (p.getInt(key, 0) != totalFp) {
                p.edit().putInt(key, totalFp).apply()
                AndroidBridgeHolder.notifyAppStateChanged()
            }
        }
    }

    override fun copyToClipboard(label: String, text: String) {
        val ctx = AndroidBridgeHolder.appContext ?: return
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(ctx, "Zkopírováno: $text", Toast.LENGTH_SHORT).show()
    }

    override fun setOnExternalStateChanged(listener: (() -> Unit)?) {
        AndroidBridgeHolder.onExternalStateChanged = listener
    }
}

actual fun getPlatformHammerBridge(): PlatformHammerBridge = AndroidHammerBridge
