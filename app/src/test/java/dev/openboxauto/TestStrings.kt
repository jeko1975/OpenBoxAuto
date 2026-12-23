package dev.openboxauto

import java.io.File

/** I testi veri delle risorse ([trForTests]), presi dai file XML: sul PC le risorse di Android non ci sono. */
class TestStrings(file: String, lang: String = "it") {
    val byName: Map<String, String> = Regex("<string name=\"(\\w+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        .findAll(dir().resolve(if (lang == "en") "values/$file" else "values-$lang/$file").readText())
        .associate { it.groupValues[1] to it.groupValues[2].replace("\\'", "'") }
    private val names = R.string::class.java.fields.filter { it.type == Int::class.javaPrimitiveType }.associate { it.getInt(null) to it.name }

    fun get(id: Int, args: Array<out Any> = emptyArray()): String = byName.getValue(names.getValue(id)).format(*args)

    fun install() { trForTests = { id, args -> get(id, args) } }

    // I test girano nella cartella del modulo o in quella del progetto.
    private fun dir() = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
}
