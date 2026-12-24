package dev.openboxauto.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextFieldTest {

    /** Come lo scrive Android 11 (Realme X2 Pro), ridotto. */
    private fun dump(display: Int = 78, shown: Boolean = true, type: String = "0x90001", options: String = "0x3") = """
        |Current Input Method Manager state:
        |  Client ClientState{59d5a73 uid=1000 pid=1798 displayId=57}:
        |  mCurMethodId=com.example.keyboard/.Ime
        |  mCurClient=ClientState{d771b7e uid=10099 pid=17042 displayId=$display} mCurSeq=811
        |  mCurFocusedWindow=android.os.BinderProxy@7ae6cfa client=ClientState{d771b7e uid=10099 pid=17042 displayId=$display}
        |  mShowRequested=true mShowExplicitlyRequested=true mShowForced=false mInputShown=$shown
        |    inputType=0x0 imeOptions=0x12000000 fieldId=0xffffffff fieldName=null actionId=0 actionLabel=null
        |Input method client state for android.view.inputmethod.InputMethodManager@ef17c1b:
        |  mServedView=null
        |  mCurrentTextBoxAttribute:
        |    inputType=$type imeOptions=$options privateImeOptions=null
        |    actionLabel=null actionId=0
        |    hintText=null label=null
        |    packageName=com.example.app autofillId=1073741826 fieldId=3 fieldName=null
        |Input method service state for com.example.Ime@561bd64:
        |    inputType=0x1 imeOptions=0x0 privateImeOptions=null
    """.trimMargin().lineSequence()

    private val search = TextField(0x90001, 3, "com.example.app/3")

    @Test fun campoAttivoSulRiquadro() = assertEquals(search, TextField.parse(dump(), 78))

    @Test fun altroDisplayTastieraChiusaONessunCampo() {
        assertNull(TextField.parse(dump(display = 0), 78))
        assertNull(TextField.parse(dump(display = 7), 78))
        assertNull(TextField.parse(dump(shown = false), 78))
        assertNull(TextField.parse(dump(type = "0x0"), 78))
        assertNull(TextField.parse(emptySequence(), 78))
    }

    /** Oltre il campo c'e' lo stato della tastiera: non si legge. */
    @Test fun siFermaAlCampo() {
        val lines = dump().takeWhile { !it.startsWith("Input method service") } + sequence { error("letto troppo") }
        assertEquals(search, TextField.parse(lines, 78))
    }

    /** Android 17 (Pixel 7): il campo viene prima di «mInputShown», con altri nomi. */
    private fun dump17(display: Int = 805, shown: Boolean = true) = """
        |  mClientController:
        |    ClientState{89a81d7 mUid=10187 mPid=30981 mSelfReportedDisplayId=505}:
        |      curSession=null
        |  mUserDataRepository:
        |      curClient=ClientState{dfa40f7 mUid=10113 mPid=32255 mSelfReportedDisplayId=$display}
        |      curEditorInfo:
        |        inputType=0x300001 imeOptions=0x10000003 privateImeOptions=null
        |        hintText=Cerca label=null
        |        packageName=com.example.app autofillId=1073741824 fieldId=2131428011 fieldName=null
        |  mStartInputHistory:
        |      inputType=0x0 imeOptions=0x0 fieldId=0x0 fieldName=null actionId=0 actionLabel=null
        |    mCurClient=ClientState{dfa40f7 mUid=10113 mPid=32255 mSelfReportedDisplayId=$display}
        |      mInputShown=$shown
    """.trimMargin().lineSequence()

    @Test fun android17() {
        val f = TextField(0x300001, 0x10000003, "com.example.app/2131428011")
        assertEquals(f, TextField.parse(dump17() + sequence { error("letto troppo") }, 805))
        assertTrue(f.enter)
        assertNull(TextField.parse(dump17(shown = false), 805))
        assertNull(TextField.parse(dump17(display = 0), 805))
    }

    @Test fun nascostaDalBlocco() {
        fun windows(display: Int, visible: Boolean) = """
            |WINDOW MANAGER WINDOWS (dumpsys window windows)
            |  Window #0 Window{91472fc u0 InputMethod}:
            |    mDisplayId=$display mSession=Session{477b195 30981:u0a10187}
            |    mPolicyVisibility=$visible mLegacyPolicyVisibilityAfterAnim=$visible mAppOpVisibility=true
        """.trimMargin().lineSequence()
        assertTrue(TextField.hiddenByLock(windows(805, false), 805))
        assertFalse(TextField.hiddenByLock(windows(805, true), 805))
        assertFalse(TextField.hiddenByLock(windows(0, false), 805))
        assertTrue(TextField.hiddenByLock(windows(0, true) + windows(805, false), 805))
        assertFalse(TextField.hiddenByLock(emptySequence(), 805))
    }

    @Test fun andataERitorno() {
        assertEquals(search, TextField.unpack(search.pack()))
        assertEquals(search.copy(asked = 77), TextField.unpack(search.copy(asked = 77).pack()))
        for (s in listOf(null, "", "1 2 3", "a b c d")) assertNull(TextField.unpack(s))
    }

    @Test fun password() {
        for (t in listOf(0x81, 0x91, 0xe1, 0x12)) assertTrue(TextField(t, 0, "").password)
        for (t in listOf(0x1, 0x11, 0x21, 0x90001, 0x2, 0x3)) assertFalse("$t", TextField(t, 0, "").password)
    }

    @Test fun invioSoloDoveCercaOApre() {
        for (o in listOf(2, 3, 0x2000003)) assertTrue(TextField(1, o, "").enter)
        for (o in listOf(0, 1, 4, 5, 6, 0x40000003)) assertFalse("$o", TextField(1, o, "").enter)
    }

    @Test fun accentoPrimaDellaLettera() {
        assertEquals("\u0300e", TextField.deadKeysFirst('è'))
        assertEquals("\u0301E", TextField.deadKeysFirst('É'))
        for (c in listOf('a', '€', 'ж')) assertEquals("$c", TextField.deadKeysFirst(c))
    }

    @Test fun ilTastoInviaDiUnaChatNonRiapre() {
        val t = KeyboardTrigger(20f)
        t.tap(100f, 300f, 1000)
        assertFalse(t.seen(null)) // l'app non l'ha ancora chiesta
        assertTrue(t.seen(search))
        t.tap(700f, 300f, 1000) // Invia
        assertFalse(t.seen(search))
        t.tap(100f, 300f, 1000) // di nuovo nel campo: il primo tocco e' lontano da Invia
        assertFalse(t.seen(search))
        t.tap(105f, 295f, 1000)
        assertTrue(t.seen(search))
    }

    /** Dopo l'Invio nella barra degli indirizzi il campo si chiude senza un tocco. */
    @Test fun dopoInvioRiapreOvunqueSiTocchiIlCampo() {
        val t = KeyboardTrigger(20f)
        t.tap(400f, 28f, 1000)
        assertTrue(t.seen(search))
        t.closed()
        t.tap(200f, 28f, 1000)
        assertTrue(t.seen(search))
    }

    @Test fun campoDiversoOTastieraRichiusaRiapre() {
        val t = KeyboardTrigger(20f)
        t.tap(100f, 300f, 1000)
        assertTrue(t.seen(search))
        t.tap(100f, 100f, 1000)
        assertTrue(t.seen(search.copy(fieldId = "com.example.app/4")))
        t.tap(400f, 200f, 1000)
        assertFalse(t.seen(null))
        t.tap(100f, 100f, 1000)
        assertTrue(t.seen(search))
    }

    /** Scheda nuova di Chrome: barra, annulla, casella al centro. E' lo stesso campo, ma la tastiera e' richiesta. */
    @Test fun stessoCampoRichiestoDopoIlToccoRiapre() {
        val t = KeyboardTrigger(20f)
        t.tap(260f, 49f, 1000)
        assertTrue(t.seen(search.copy(asked = 1200)))
        t.tap(265f, 213f, 5000)
        assertFalse(t.seen(search.copy(asked = 1200))) // non l'ha ancora chiesta
        assertTrue(t.seen(search.copy(asked = 5200)))
        t.tap(700f, 300f, 9000)
        assertFalse(t.seen(search.copy(asked = 5200)))
    }

    @Test fun oraDellUltimaRichiestaSulRiquadro() {
        fun entry(at: Int, reason: String, display: Int, id: String) = """
            |    time=2026-12-24 08:37:03.293 (timestamp=$at)
            |    reason=$reason inFullscreenMode=false
            |    requestClient=ClientState{6cf6fda uid=10160 pid=23643 $id=$display}
        """.trimMargin().lines()
        fun history(d: Int, id: String) = entry(100, "SHOW_SOFT_INPUT", d, id) + entry(200, "SHOW_SOFT_INPUT", d, id) +
            entry(300, "SHOW_SOFT_INPUT", 0, id) + entry(400, "HIDE_SOFT_INPUT", d, id)
        val old = dump().toList().toMutableList()
        old.addAll(old.indexOfFirst { it.startsWith("Input method client") }, history(78, "displayId"))
        assertEquals(search.copy(asked = 200), TextField.parse(old.asSequence(), 78))
        val new = dump17().toList().toMutableList()
        new.addAll(new.indexOfFirst { "    mCurClient=" in it }, history(805, "mSelfReportedDisplayId"))
        assertEquals(200L, TextField.parse(new.asSequence(), 805)?.asked)
    }
}
