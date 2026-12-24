package dev.openboxauto.smarthome

import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Una chiamata https, una volta sola: niente rinvii (l'indirizzo e' un segreto) e niente nuovi tentativi, perche' un secondo
 * invio puo' richiudere un cancello. Le eccezioni non escono da qui: il loro testo puo' contenere l'indirizzo.
 */
internal object SmartCall {
    /** [code] = 0 se non c'e' stata risposta. */
    class Result(val outcome: SmartOutcome, val code: Int = 0)

    private const val MAX_BODY = 4096

    fun send(url: String, post: Boolean): Result {
        val c = runCatching { URL(url).openConnection() as HttpsURLConnection }.getOrNull() ?: return Result(SmartOutcome.NOT_SENT)
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 12_000
            c.instanceFollowRedirects = false
            c.useCaches = false
            // Collegamento nuovo ogni volta: su uno riusato e caduto Android rimanda la richiesta da solo.
            c.setRequestProperty("Connection", "close")
            c.setRequestProperty("User-Agent", "OpenBoxAuto")
            if (post) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setFixedLengthStreamingMode(0)
            }
            try {
                c.connect()
            } catch (e: IOException) {
                return Result(SmartOutcome.NOT_SENT)
            }
            // Da qui il comando puo' essere arrivato anche se la risposta manca.
            if (post) c.outputStream.close()
            val code = c.responseCode
            return Result(SmartRules.outcome(code, runCatching { body(c, code) }.getOrDefault("")), code)
        } catch (e: Exception) {
            return Result(SmartOutcome.UNKNOWN)
        } finally {
            c.disconnect()
        }
    }

    private fun body(c: HttpsURLConnection, code: Int): String {
        val input = (if (code >= 400) c.errorStream else c.inputStream) ?: return ""
        return input.use {
            val b = ByteArray(MAX_BODY)
            var n = 0
            while (n < b.size) {
                val r = it.read(b, n, b.size - n)
                if (r < 0) break
                n += r
            }
            String(b, 0, n)
        }
    }
}
