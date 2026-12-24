package dev.openboxauto.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.openboxauto.R
import dev.openboxauto.tr

/**
 * La tastiera di Android Auto (con il suo microfono; in movimento decide lei se bloccarsi). [done] riceve il testo
 * confermato, o null se si chiude senza confermare.
 */
class KeyboardScreen(carContext: CarContext, private val done: (String?) -> Unit) : Screen(carContext) {

    private var submitted = false

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                if (!submitted) done(null)
            }
        })
    }

    override fun onGetTemplate(): Template =
        SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchSubmitted(searchText: String) {
                submitted = true
                hostCall("tastiera") { screenManager.pop() }
                done(searchText)
            }
        })
            .setHeaderAction(Action.BACK)
            .setSearchHint(tr(R.string.car_keyboard_hint))
            .setShowKeyboardByDefault(true)
            .build()
}
