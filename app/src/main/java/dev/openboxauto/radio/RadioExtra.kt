package dev.openboxauto.radio

/**
 * Canali che Radio Browser non ha, coi flussi che l'emittente da' a chiunque apra il suo sito. Si uniscono all'elenco del loro
 * paese in memoria, non nella copia scaricata; se un giorno Radio Browser li avra', restano i suoi. Gli stessi
 * di OpenRadioTuner. Senza Android (test: RadioExtraTest).
 */
internal object RadioExtra {
    /** Comincia cosi' il loro id: a Radio Browser non si chiede. */
    const val MARK = "app-"

    private fun extra(id: String, name: String, country: String, bitrate: Int, tags: String, site: String, url: String, logo: String) =
        Station(MARK + id, name, url, true, logo, country, "", "AAC", bitrate, tags, site)

    // Da play.rtl.it, 30/12/2026.
    val ALL = listOf(
        extra("rtl-1025-caliente", "RTL 102.5 Caliente", "IT", 192, "latin,reggaeton", "play.rtl.it",
            "https://dd782ed59e2a4e86aabf6fc508674b59.msvdn.net/live/S8448465/TxhFMf45Q7cw/playlist_audio.m3u8",
            "https://cloud.rtl.it/channel/300x300/rtl-1025-caliente-square-site-uhnat.png"),
        extra("rtl-1025-napule", "RTL 102.5 Napulè", "IT", 192, "italian music", "play.rtl.it",
            "https://dd782ed59e2a4e86aabf6fc508674b59.msvdn.net/live/S27134503/jL8HEhj1u65W/playlist_audio.m3u8",
            "https://cloud.rtl.it/channel/300x300/rtl-1025-napula-tttj6.png"),
        extra("rtl-1025-christmas", "RTL 102.5 Very Normal Christmas", "IT", 128, "christmas", "play.rtl.it",
            "https://dd782ed59e2a4e86aabf6fc508674b59.msvdn.net/live/S73981353/4CHSxGkb6LG4/playlist_audio.m3u8",
            "https://cloud.rtl.it/channel/300x300/rtl-1025-jjffs.png"),
    )

    /** [list], l'elenco di [country], coi canali che gli mancano in fondo. */
    fun with(country: String, list: List<Station>): List<Station> {
        val names = list.mapTo(HashSet()) { RadioRules.same(it.name) }
        val urls = list.mapTo(HashSet()) { it.url }
        return list + ALL.filter { it.country == country && RadioRules.same(it.name) !in names && it.url !in urls }
    }

    fun byId(id: String) = ALL.firstOrNull { it.id == id }
}
