package dev.openboxauto.car

import android.widget.TextView

/** Scrive [t] solo se e' cambiato: nel giro di ogni secondo riscrivere lo stesso testo lo reimpagina e ridisegna. */
internal fun TextView.put(t: CharSequence) {
    if (text.toString() != t.toString()) text = t
}
