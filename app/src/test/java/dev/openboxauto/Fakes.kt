package dev.openboxauto

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import java.io.File

/** Preferenze in memoria, con la stessa severita' di Android sui tipi (ClassCastException). */
class FakePrefs : SharedPreferences {
    val map = HashMap<String, Any>()
    /** Chiavi di ogni scrittura, per le prove di cio' che deve cambiare insieme. */
    var onCommit: ((Set<String>) -> Unit)? = null

    override fun getAll(): MutableMap<String, *> = HashMap(map)
    @Suppress("UNCHECKED_CAST")
    private fun <T> get(key: String?, def: T): T = if (key in map) map[key] as T else def
    override fun getString(key: String?, defValue: String?): String? = get<Any?>(key, defValue) as String?
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?) = get<Any?>(key, defValues) as MutableSet<String>?
    override fun getInt(key: String?, defValue: Int): Int = get<Any>(key, defValue) as Int
    override fun getLong(key: String?, defValue: Long): Long = get<Any>(key, defValue) as Long
    override fun getFloat(key: String?, defValue: Float): Float = get<Any>(key, defValue) as Float
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = get<Any>(key, defValue) as Boolean
    override fun contains(key: String?) = key in map
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun edit() = object : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private fun put(key: String?, v: Any?) = apply { changes[key!!] = v }
        override fun putString(key: String?, value: String?) = put(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values)
        override fun putInt(key: String?, value: Int) = put(key, value)
        override fun putLong(key: String?, value: Long) = put(key, value)
        override fun putFloat(key: String?, value: Float) = put(key, value)
        override fun putBoolean(key: String?, value: Boolean) = put(key, value)
        override fun remove(key: String?) = put(key, null)
        override fun clear() = apply { map.keys.forEach { changes[it] = null } }
        override fun commit(): Boolean { onCommit?.invoke(changes.keys.toSet()); changes.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }; return true }
        override fun apply() { commit() }
    }
}

/** Un telefono finto: preferenze in memoria e file in [dir]. Nessuna app installata, nessun permesso. */
class FakeContext(private val dir: File) : ContextWrapper(null) {
    private val prefs = HashMap<String, FakePrefs>()

    fun prefs(name: String = LauncherPrefs.PREFS): FakePrefs = prefs.getOrPut(name) {
        // Backup cerca i file di preferenze sul disco.
        File(dir, "shared_prefs").mkdirs()
        File(dir, "shared_prefs/$name.xml").createNewFile()
        FakePrefs()
    }

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs(name)
    override fun getApplicationContext(): Context = this
    override fun getApplicationInfo() = ApplicationInfo().also { it.dataDir = dir.path }
    override fun getFilesDir(): File = File(dir, "files").also { it.mkdirs() }
    override fun getCacheDir(): File = File(dir, "cache").also { it.mkdirs() }
    override fun checkSelfPermission(permission: String): Int = -1
    override fun getPackageName() = "dev.openboxauto"
}
