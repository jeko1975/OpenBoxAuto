package dev.openboxauto.service

/**
 * Reinstallazione dell'app dal suo stesso APK, dichiarando il Play Store come provenienza: Android Auto puo'
 * nascondere le app per l'auto che arrivano da altrove ([dev.openboxauto.InstallSource]). Le impostazioni restano.
 *
 * Lo fa la shell in un processo staccato, perche' a meta' muoiono tutti e due i pezzi: l'app la chiude Android, e il
 * servizio esce da solo quando il suo APK non c'e' piu' ([ShellMain]). Senza Wi-Fi nessuno lo riavvierebbe (niente
 * Debug wireless), quindi in viaggio resterebbe l'icona senza i riquadri: lo rilancia lo script, dall'APK nuovo.
 */
object Reinstall {

    const val PLAY_STORE = "com.android.vending"

    /** Scrive qualcosa solo se non riesce: dopo l'installazione nessuno legge piu' (e scrivere lo chiuderebbe). */
    fun script(pkg: String): String {
        val find = "apk=\$(pm path $pkg 2>/dev/null | grep '/base\\.apk\$' | head -n 1); apk=\${apk#package:}"
        return listOf(
            find,
            "if [ ! -f \"\$apk\" ]; then echo \"APK?\"; exit 1; fi",
            "out=\$(pm install -r -i $PLAY_STORE \"\$apk\" 2>&1)",
            "case \"\$out\" in *Success*) ;; *) echo \"\$out\"; exit 1 ;; esac",
            find,
            ShellMain.command("\"\$apk\""),
            "am start --display 0 -n $pkg/.MainActivity >/dev/null 2>&1",
        ).joinToString("\n")
    }

    /** Bloccante. Torna solo se non e' riuscita: il testo di Android. */
    fun run(pkg: String): String {
        val p = ProcessBuilder("setsid", "sh", "-c", script(pkg)).redirectErrorStream(true).start()
        p.outputStream.close()
        val out = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        return out
    }
}
