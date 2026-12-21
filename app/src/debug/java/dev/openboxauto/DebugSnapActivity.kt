package dev.openboxauto

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import dev.openboxauto.car.CarPaneState
import java.io.File

/**
 * Solo build di debug: salva in PNG il cruscotto di ogni riquadro dell'auto, per vederlo senza
 * il DHU (screencap non cattura i display virtuali). Disegno software: gli angoli tagliati dal
 * contorno (clipToOutline) possono uscire squadrati.
 *
 * adb shell am start -n dev.openboxauto/.DebugSnapActivity                       (un'immagine)
 * --ei frames <n> --ei every <ms>   piu' immagini a distanza di <ms> (es. il movimento del meteo)
 * File: /sdcard/Android/data/dev.openboxauto/files/snap/snap_<display>_<n>.png
 */
class DebugSnapActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val frames = intent.getIntExtra("frames", 1).coerceIn(1, 30)
        val every = intent.getIntExtra("every", 1000).toLong().coerceAtLeast(50)
        val dir = File(getExternalFilesDir(null), "snap").apply { mkdirs() }
        val ids = getSystemService(DisplayManager::class.java)?.displays
            ?.filter { it.name == "OpenBoxAuto-car" }?.map { it.displayId }.orEmpty()
        val handler = Handler(Looper.getMainLooper())
        for (n in 0 until frames) handler.postDelayed({
            for (id in ids) {
                val view = CarPaneState.dashboard(id)?.window?.decorView ?: continue
                if (view.width == 0 || view.height == 0) continue
                val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bmp))
                File(dir, "snap_${id}_$n.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
                Diag.log("Istantanea del cruscotto: display $id, immagine $n")
            }
        }, 300 + n * every)
        finish()
    }
}
