package dev.openboxauto.crash

import java.io.File

/**
 * Le chiusure registrate: un file di testo per una in [dir], col necessario per l'elenco nel nome
 * («ora_processo_tipo_pid_firma.txt»). Al massimo [MAX_COUNT], di cui [MAX_SAME] dello stesso errore, per
 * [MAX_AGE_MS]; ogni file si ferma a [MAX_CHARS].
 */
internal class CrashStore(private val dir: File) {

    enum class Proc(val key: String) { APP("app"), SERVICE("service") }

    class Entry(val file: File, val at: Long, val proc: Proc, val kind: CrashKind, val pid: Int, val signature: String) {
        val name: String get() = file.name
    }

    companion object {
        const val MAX_COUNT = 20
        const val MAX_SAME = 4
        const val MAX_CHARS = 32_000
        const val MAX_AGE_MS = 60L * 24 * 60 * 60 * 1000
        private val NAME = Regex("(\\d+)_([a-z]+)_([a-z]+)_(\\d+)_([0-9a-f]+)\\.txt")

        fun parse(file: File): Entry? {
            val (at, proc, kind, pid, sig) = NAME.matchEntire(file.name)?.destructured ?: return null
            return Entry(file, at.toLongOrNull() ?: return null, Proc.entries.firstOrNull { it.key == proc } ?: return null,
                CrashKind.of(kind) ?: return null, pid.toIntOrNull() ?: return null, sig)
        }
    }

    /** Dal gestore degli errori: solo creare la cartella e scrivere. */
    fun write(at: Long, proc: Proc, kind: CrashKind, pid: Int, signature: String, text: String): File {
        dir.mkdirs()
        val f = File(dir, "${at}_${proc.key}_${kind.key}_${pid}_$signature.txt")
        f.writeText(if (text.length > MAX_CHARS) text.take(MAX_CHARS) + "\n… (tagliato)\n" else text)
        return f
    }

    /** Dalla piu' recente. */
    fun list(): List<Entry> = dir.listFiles().orEmpty().mapNotNull { parse(it) }.sortedByDescending { it.at }

    fun find(name: String): Entry? = list().firstOrNull { it.name == name }

    fun prune(now: Long) {
        val same = HashMap<String, Int>()
        var kept = 0 // quelli tolti perche' uguali non contano: un errore ripetuto non scaccia gli altri
        for (e in list()) {
            val n = same.merge("${e.proc}${e.kind}${e.signature}", 1, Int::plus)!!
            if (kept >= MAX_COUNT || n > MAX_SAME || now - e.at > MAX_AGE_MS) e.file.delete() else kept++
        }
    }

    fun delete(name: String) { find(name)?.file?.delete() }

    fun deleteAll() = list().forEach { it.file.delete() }
}
