package dev.openboxauto.car

/**
 * Telefono caldo: animazioni e sfondi animati fermi finche' si raffredda, senza toccare le preferenze.
 * Lo comanda [dev.openboxauto.drive.DriveAlerts]; vale in tutta l'app, auto e telefono. Si fermano i
 * movimenti continui (sfondi, cielo, icone del meteo) e K.I.T.T. rallenta; i passaggi brevi di un valore restano.
 *
 * La risoluzione dei riquadri ([RenderScale]) non si tocca: cambiarla ridimensiona i display e le app
 * aperte potrebbero ripartire mentre si guida. Dal thread principale, come [CarScreen].
 */
object AnimationSaver {
    private val listeners = LinkedHashSet<() -> Unit>()

    var on = false
        set(v) {
            if (field == v) return
            field = v
            listeners.toList().forEach { it() }
        }

    /** Da togliere con [unlisten] quando la vista si stacca. */
    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
}
