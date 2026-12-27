package dev.openboxauto.crash

import android.app.ApplicationExitInfo

/** Perche' un processo si e' chiuso; [text] e' per il registro, i testi delle schermate stanno in [CrashUi]. */
enum class CrashKind(val key: String, val text: String) {
    JAVA("java", "errore non gestito"),
    ANR("anr", "blocco: non rispondeva piu'"),
    NATIVE("native", "errore nativo (librerie di sistema o grafica)"),
    MEMORY("memory", "memoria del telefono finita"),
    RESOURCES("resources", "troppe risorse usate"),
    SYSTEM("system", "chiusura decisa dal sistema");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key }

        /** SIGILL, SIGTRAP, SIGABRT, SIGBUS, SIGFPE, SIGSEGV, SIGSYS: il processo si e' rotto, non l'hanno chiuso. */
        private val FATAL_SIGNALS = setOf(4, 5, 6, 7, 8, 11, 31)

        /**
         * Il motivo detto da Android (ApplicationExitInfo), o null se e' una chiusura normale: aggiornamento, arresto
         * chiesto dall'utente, permesso tolto. Il sistema chiude di continuo le app in sottofondo per fare posto:
         * quelle chiusure contano solo se l'app era in uso ([inUse]: auto collegata o una schermata aperta) e non la si stava
         * aggiornando ([updating]): ColorOS allora scrive un motivo generico invece di «aggiornamento».
         */
        fun ofExit(reason: Int, status: Int, inUse: Boolean, updating: Boolean = false): CrashKind? = when (reason) {
            ApplicationExitInfo.REASON_CRASH -> JAVA
            ApplicationExitInfo.REASON_CRASH_NATIVE -> NATIVE
            ApplicationExitInfo.REASON_ANR -> ANR
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> SYSTEM
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> RESOURCES
            ApplicationExitInfo.REASON_SIGNALED -> if (status in FATAL_SIGNALS) NATIVE else SYSTEM.takeIf { inUse && !updating }
            ApplicationExitInfo.REASON_LOW_MEMORY -> MEMORY.takeIf { inUse }
            ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED,
            ApplicationExitInfo.REASON_PERMISSION_CHANGE, ApplicationExitInfo.REASON_PACKAGE_UPDATED,
            ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> null
            else -> SYSTEM.takeIf { inUse && !updating }
        }

        /** Se una chiusura delle [at] fa parte dell'installazione finita alle [updated]: l'app si chiude un attimo prima o dopo. */
        fun duringUpdate(at: Long, updated: Long) = updated > 0 && at - updated in -10_000L..10_000L
    }
}
