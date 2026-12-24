package dev.openboxauto

import android.graphics.Typeface
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import dev.openboxauto.PhoneUi.dp

/** Scelta del profilo dalla configurazione, dopo il primo avvio: vedi [SetupProfileUi]. */
class SetupProfileActivity : ComponentActivity() {
    private lateinit var page: LinearLayout
    private val profiles = SetupProfileUi(this) { draw() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 32))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(PhoneUi.BG)
            addView(page)
        })
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    private fun draw() {
        page.removeAllViews()
        page.addView(TextView(this).apply {
            text = getString(R.string.profile_title)
            textSize = 24f
            setTextColor(PhoneUi.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        page.addView(TextView(this).apply {
            text = getString(R.string.profile_intro_later)
            textSize = 14f
            setTextColor(PhoneUi.MUTED)
            setPadding(0, dp(context, 4), 0, 0)
        })
        page.addView(profiles.view())
    }
}
