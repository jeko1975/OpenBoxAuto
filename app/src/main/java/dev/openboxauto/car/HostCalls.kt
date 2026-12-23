package dev.openboxauto.car

import androidx.car.app.HostException
import dev.openboxauto.Diag

/**
 * Chiama Android Auto senza che l'app si chiuda se intanto l'auto si e' staccata: la libreria
 * lancia [HostException] a chi chiama un'auto che non c'e' piu'. Non serve altro: Android Auto
 * scollega il servizio e la sessione finisce da se' (onDestroy). Gli altri errori passano.
 */
internal inline fun hostCall(
    what: String,
    lost: (String) -> Unit = { Diag.log(it) },
    call: () -> Unit,
): Boolean = try {
    call()
    true
} catch (e: HostException) {
    val why = generateSequence<Throwable>(e) { it.cause }.take(5).last() // la libreria ne mette uno dentro l'altro
    lost("Sessione auto: l'auto non risponde piu' ($what): ${why.message}")
    false
}
