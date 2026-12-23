package cz.mares.foehammer

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashRecorder()
        super.onCreate(savedInstanceState)
        AndroidBridgeHolder.init(applicationContext)

        val crashPrefs = getSharedPreferences("foe_hammer_crash", Context.MODE_PRIVATE)
        val previousCrash = crashPrefs.getString("crash_log", null)
        if (!previousCrash.isNullOrBlank()) {
            crashPrefs.edit().remove("crash_log").commit()
            showDiagnosticView(previousCrash)
            return
        }

        try {
            enableEdgeToEdge()
        } catch (_: Throwable) {}

        setContent {
            App()
        }
    }

    override fun onResume() {
        super.onResume()
        AndroidBridgeHolder.onSettingsUpdated?.invoke()
        AndroidBridgeHolder.notifyAppStateChanged()
    }

    private fun installCrashRecorder() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        if (prev?.javaClass?.name?.contains("FoeHammerCrashHandler") == true) return
        Thread.setDefaultUncaughtExceptionHandler(object : Thread.UncaughtExceptionHandler {
            override fun uncaughtException(t: Thread, e: Throwable) {
                try {
                    getSharedPreferences("foe_hammer_crash", Context.MODE_PRIVATE)
                        .edit()
                        .putString("crash_log", e.stackTraceToString().take(8000))
                        .commit()
                } catch (_: Throwable) {}
                prev?.uncaughtException(t, e)
            }
        })
    }

    private fun showDiagnosticView(trace: String) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FF0E131D"))
            setPadding(48, 96, 48, 48)
        }
        root.addView(TextView(this).apply {
            text = "Zachycený detail chyby při startu:"
            setTextColor(Color.parseColor("#FFF59E0B"))
            textSize = 16f
        })
        root.addView(Button(this).apply {
            text = "📋 Zkopírovat chybu do schránky"
            setOnClickListener {
                AndroidHammerBridge.copyToClipboard("CrashLog", trace)
            }
        })
        root.addView(Button(this).apply {
            text = "▶️ Zkusit spustit aplikaci znovu"
            setOnClickListener {
                recreate()
            }
        })
        val scroll = ScrollView(this)
        scroll.addView(TextView(this).apply {
            text = trace
            setTextColor(Color.WHITE)
            textSize = 11f
            setPadding(0, 24, 0, 24)
        })
        root.addView(scroll)
        setContentView(root)
    }
}
