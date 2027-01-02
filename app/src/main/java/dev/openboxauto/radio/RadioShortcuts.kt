package dev.openboxauto.radio

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Icon
import dev.openboxauto.car.PhoneRadioActivity
import dev.openboxauto.car.StationArt
import org.json.JSONObject

/** Una radio messa nella Home. */
internal object RadioShortcuts {
    const val ACTION = "dev.openboxauto.PLAY"
    private const val EXTRA = "station"
    /** false se la Home non le accetta. */
    fun pin(c: Context, s: Station): Boolean = runCatching { c.getSystemService(ShortcutManager::class.java).let { it.isRequestPinShortcutSupported && it.requestPinShortcut(info(c, s), null) } }.getOrDefault(false)

    private fun info(c: Context, s: Station) = ShortcutInfo.Builder(c, s.id).setShortLabel(s.name.ifBlank { "Radio" })
        .setIcon(Icon.createWithBitmap(Radio.art(s) {} ?: initials(s)))
        .setIntent(Intent(c, PhoneRadioActivity::class.java).setAction(ACTION).putExtra(EXTRA, s.toJson().toString()))
        .build()

    fun station(i: Intent): Station? = if (i.action != ACTION) null else runCatching { Station.fromJson(JSONObject(i.getStringExtra(EXTRA)!!)) }.getOrNull()

    /** Le iniziali su fondo colorato, per chi non ha il logo. */
    private fun initials(s: Station) = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).also {
        StationArt.paint(Canvas(it), RectF(0f, 0f, SIDE.toFloat(), SIDE.toFloat()), 0f, null, s, Paint(Paint.ANTI_ALIAS_FLAG))
    }
    private const val SIDE = 192
}
