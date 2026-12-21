package dev.openboxauto

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Standby senza root: schermo nero a luminosita' minima e telefono sveglio.
 * Sull'AMOLED del GT2 i pixel neri sono spenti, quindi consuma quasi come a schermo spento.
 * Con il root (prototipo 2) il pannello verra' spento davvero lasciando il sistema acceso.
 * Tieni premuto per uscire.
 */
class StandbyActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 0.01f }

        val hint = TextView(this).apply {
            text = getString(R.string.setup_standby_hint)
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(
                hint,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            setOnLongClickListener { finish(); true }
        }
        setContentView(root)
        hint.postDelayed({ hint.visibility = View.INVISIBLE }, 3000)
        hideSystemBars(root)
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars(root: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            root.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }
}
