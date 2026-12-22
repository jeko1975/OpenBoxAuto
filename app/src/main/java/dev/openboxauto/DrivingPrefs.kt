package dev.openboxauto

import android.content.Context
import android.content.pm.ApplicationInfo

/**
 * "Mostra video in movimento": acceso di serie in questa versione (APK fuori dallo Store).
 * Spento, con l'auto in movimento i riquadri che mostrano un'app video vengono coperti
 * (SurfaceRenderer + MotionMonitor). L'audio continua: si nasconde solo l'immagine.
 *
 * Versione per il Play Store: [SWITCH_AVAILABLE] = false. L'interruttore sparisce dalla
 * configurazione e i video in movimento restano sempre nascosti (regole di Android Auto
 * sulla distrazione del guidatore).
 */
object DrivingPrefs {

    /** false nella versione per il Play Store. */
    const val SWITCH_AVAILABLE = true

    const val KEY = "video_in_motion"

    /** Solo prove: velocita' finta in km/h (DebugDriveActivity); -1 = GPS vero. */
    const val KEY_SIM_KMH = "drive_sim_kmh"

    /** Solo prove: con la velocita' finta anche un percorso finto per il viaggio (DebugDriveActivity). */
    const val KEY_SIM_ROUTE = "drive_sim_route"

    /** Solo prove: miglia e mph anche fuori da US/GB (DebugDriveActivity, [Trip.miles]). */
    const val KEY_SIM_MILES = "drive_sim_miles"

    fun videoInMotion(context: Context): Boolean =
        SWITCH_AVAILABLE && LauncherPrefs.prefs(context).getBoolean(KEY, true)

    fun setVideoInMotion(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY, on).apply()
        Diag.log(if (on) "Video in movimento: mostrati" else "Video in movimento: nascosti")
    }

    fun simulatedKmh(context: Context): Int = LauncherPrefs.prefs(context).getInt(KEY_SIM_KMH, -1)

    fun simulatedRoute(context: Context): Boolean = LauncherPrefs.prefs(context).getBoolean(KEY_SIM_ROUTE, false)

    /** App video note (oltre a quelle che si dichiarano "video" nel manifest). */
    private val VIDEO_PACKAGES = setOf(
        "com.google.android.youtube",
        "com.google.android.apps.youtube.kids",
        "com.netflix.mediaclient",
        "com.amazon.avod.thirdpartyclient",
        "com.disney.disneyplus",
        "it.rainet.raiplay", "it.rai.raiplay",
        "it.mediaset.mediasetplay", "it.mediaset.infinity",
        "com.dazn", "com.now.tv.android", "it.sky.anywhere", "com.skygo.it",
        "tv.twitch.android.app",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "org.videolan.vlc", "com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro",
        "org.xbmc.kodi", "com.plexapp.android", "com.vimeo.android.videoapp",
        "com.apple.atve.androidtv.appletv", "com.hbo.hbonow", "com.wbd.stream",
        "com.google.android.videos", "com.facebook.katana.video",
    )

    private val cache = mutableMapOf<String, Boolean>()

    /** L'app mostra video? Lista nota o categoria "video" dichiarata dall'app. */
    fun isVideoApp(context: Context, pkg: String): Boolean = synchronized(cache) {
        cache.getOrPut(pkg) {
            pkg in VIDEO_PACKAGES || runCatching {
                context.packageManager.getApplicationInfo(pkg, 0).category == ApplicationInfo.CATEGORY_VIDEO
            }.getOrDefault(false)
        }
    }
}
