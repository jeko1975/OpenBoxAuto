package dev.openboxauto.car

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import dev.openboxauto.R
import dev.openboxauto.tr

/**
 * Categorie della griglia delle app sull'auto (filtri in alto, come il cassetto di Ottocast).
 * Prima i pacchetti noti, poi la categoria che l'app dichiara nel manifest.
 */
object AppCategories {

    /** Il nome dell'enum e' l'id stabile; il testo mostrato viene dalle risorse. */
    enum class Cat(@StringRes private val labelRes: Int) {
        ALL(R.string.car_cat_all), NAV(R.string.car_cat_nav), MUSIC(R.string.car_cat_music),
        VIDEO(R.string.car_cat_video), CHAT(R.string.car_cat_chat), OTHER(R.string.car_cat_other);

        val label: String get() = tr(labelRes)
    }

    private val known = mapOf(
        Cat.NAV to listOf("com.google.android.apps.maps", "com.waze", "com.sygic.", "com.here.app",
            "net.osmand", "com.tomtom.", "it.tomtom.", "com.mapfactor.", "com.google.android.apps.mapslite"),
        Cat.MUSIC to listOf("com.spotify.music", "com.google.android.apps.youtube.music", "deezer.android",
            "com.amazon.mp3", "com.apple.android.music", "com.soundcloud.", "fm.castbox", "com.audible.",
            "com.google.android.apps.podcasts", "com.coloros.music", "com.oppo.music", "com.heytap.music",
            "tunein.player", "com.radio.", "it.rds.", "it.rtl.", "com.shazam."),
        Cat.VIDEO to listOf("com.google.android.youtube", "com.netflix.", "com.amazon.avod", "com.disney.",
            "it.rainet.raiplay", "it.rai.", "it.mediaset.", "com.dazn", "tv.twitch.", "org.videolan.vlc",
            "com.mxtech.", "org.xbmc.kodi", "com.plexapp.", "com.now.tv", "it.sky."),
        Cat.CHAT to listOf("com.whatsapp", "org.telegram.", "com.google.android.apps.messaging",
            "com.android.mms", "com.google.android.gm", "com.android.contacts", "com.google.android.contacts",
            "com.android.dialer", "com.google.android.dialer", "com.facebook.orca", "com.skype.",
            "com.microsoft.teams", "us.zoom.", "com.instagram.", "org.thoughtcrime.securesms",
            "com.android.incallui", "com.coloros.mms", "com.oplus.dialer"),
    )

    fun of(pm: PackageManager, pkg: String): Cat {
        known.entries.firstOrNull { (_, list) -> list.any { pkg == it || (it.endsWith(".") && pkg.startsWith(it)) || pkg.startsWith("$it.") } }
            ?.let { return it.key }
        val category = runCatching { pm.getApplicationInfo(pkg, 0).category }.getOrDefault(ApplicationInfo.CATEGORY_UNDEFINED)
        return when (category) {
            ApplicationInfo.CATEGORY_MAPS -> Cat.NAV
            ApplicationInfo.CATEGORY_AUDIO -> Cat.MUSIC
            ApplicationInfo.CATEGORY_VIDEO -> Cat.VIDEO
            ApplicationInfo.CATEGORY_SOCIAL -> Cat.CHAT
            else -> Cat.OTHER
        }
    }
}
