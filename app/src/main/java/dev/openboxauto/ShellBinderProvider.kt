package dev.openboxauto

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import dev.openboxauto.service.ShellMain

/**
 * Riceve il binder del servizio dal processo shell ([ShellMain]), che chiama
 * `call("sendBinder")` con getContentProviderExternal. Accetta solo chiamate dalla shell
 * (uid 2000) o da root: qualsiasi altra app potrebbe altrimenti spacciarsi per il servizio.
 * Restituisce un gettone dell'app, cosi' il processo shell sa quando l'app muore.
 */
class ShellBinderProvider : ContentProvider() {

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != ShellMain.METHOD_SEND_BINDER) return null
        val uid = Binder.getCallingUid()
        if (uid != Process.SHELL_UID && uid != Process.ROOT_UID) {
            Diag.log("Binder del servizio rifiutato: chiamata da uid $uid")
            return null
        }
        val binder = extras?.getBinder(ShellMain.EXTRA_BINDER) ?: return null
        ServiceBridge.onShellBinder(binder, extras.getInt(ShellMain.EXTRA_VERSION))
        return Bundle().apply { putBinder(ShellMain.EXTRA_TOKEN, APP_TOKEN) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        /** Vive quanto il processo dell'app: il processo shell ci si aggancia con linkToDeath. */
        private val APP_TOKEN = Binder()
    }
}
