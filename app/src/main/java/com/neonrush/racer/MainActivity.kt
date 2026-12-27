package com.neonrush.racer

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.neonrush.racer.game.GameController
import com.neonrush.racer.ui.GameScreen

/**
 * Single-activity host. Portrait is locked in the manifest; the activity keeps the
 * screen on, hides the system bars and forwards its lifecycle to the game.
 */
class MainActivity : ComponentActivity() {
    private lateinit var controller: GameController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_MUSIC
        hideSystemBars()

        // "dirty" stays true only if the app died while in the foreground.
        if (crashPrefs().getBoolean("dirty", false)) {
            setDirty(false)
            showCrashReport()
            return
        }
        setDirty(true)
        controller = GameController(this)
        setContent { GameScreen(controller) }
    }

    override fun onResume() {
        super.onResume()
        if (!::controller.isInitialized) return
        setDirty(true)
        controller.onResume()
    }

    override fun onPause() {
        if (::controller.isInitialized) {
            setDirty(false)
            controller.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        if (::controller.isInitialized) controller.onDestroy()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun crashPrefs() = getSharedPreferences("crash", MODE_PRIVATE)

    // commit(), not apply(): the value must reach disk before a native crash.
    private fun setDirty(value: Boolean) {
        crashPrefs().edit().putBoolean("dirty", value).commit()
    }

    /** Shows this app's own recent warnings and errors, with a copy button. */
    private fun showCrashReport() {
        val log = runCatching {
            Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "300", "*:W"))
                .inputStream.bufferedReader().readText()
        }.getOrElse { it.toString() }
        val report = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n$log"

        val copy = Button(this).apply {
            text = "Copy crash report"
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("crash", report))
            }
        }
        val body = TextView(this).apply {
            text = report
            textSize = 11f
            setTextColor(Color.WHITE)
            setTextIsSelectable(true)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(24, 96, 24, 96)
            addView(copy)
            addView(ScrollView(context).apply { addView(body) })
        }
        setContentView(column)
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
