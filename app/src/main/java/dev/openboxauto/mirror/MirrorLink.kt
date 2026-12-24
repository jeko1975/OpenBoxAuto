package dev.openboxauto.mirror

import dev.openboxauto.adb.AdbPairing
import dev.openboxauto.adb.Spake2
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Uno dei due telefoni: identificativo casuale (non dice niente del telefono) e nome da mostrare. */
class MirrorId(val id: ByteArray, val name: String) {
    val key: String get() = id.joinToString("") { "%02x".format(it) }
}

/** Le chiavi dei telefoni gia' abbinati. */
interface MirrorKeys {
    fun get(id: String): ByteArray?
    fun put(id: String, name: String, key: ByteArray)
    fun remove(id: String)
}

/**
 * Collegamento cifrato fra il telefono che trasmette lo schermo e quello in auto.
 *
 * La prima volta l'auto mostra un codice di 6 cifre e i due concordano una chiave con [Spake2] (la stessa
 * dell'accoppiamento di adb): chi ascolta la rete non puo' provare i codici a tavolino, e chi si finge l'altro ha un
 * tentativo solo. La chiave resta sui due telefoni e dalla volta dopo il codice non serve.
 *
 * A ogni collegamento le chiavi dei due versi cambiano (numeri casuali di entrambi). Ogni pacchetto e' AES-256-GCM con un
 * contatore: uno alterato, ripetuto o fuori ordine chiude il collegamento.
 */
class MirrorLink private constructor(
    private val input: DataInputStream,
    private val output: DataOutputStream,
    private val txKey: SecretKeySpec,
    private val rxKey: SecretKeySpec,
    val peer: MirrorId,
) {
    class Frame(val type: Int, val data: ByteArray)

    class WrongCode : IOException("codice sbagliato")
    class NoCode : IOException("codice non dato")
    /** L'altro non riconosce piu' la chiave: al prossimo collegamento si rifa' l'abbinamento. */
    class KeyLost : IOException("abbinamento non piu' valido")
    class NotMirror : IOException("non e' OpenBoxAuto")

    private var txCount = 0L
    private var rxCount = 0L
    private val tx = Cipher.getInstance(GCM)
    private val rx = Cipher.getInstance(GCM)

    /** Da qualsiasi thread. */
    @Synchronized
    fun send(type: Int, data: ByteArray = EMPTY) {
        require(data.size < MAX_FRAME) { "pacchetto di ${data.size} byte" }
        val header = ByteBuffer.allocate(4).putInt(data.size + 1 + TAG).array()
        tx.init(Cipher.ENCRYPT_MODE, txKey, GCMParameterSpec(TAG * 8, nonce(txCount++)))
        tx.updateAAD(header)
        val first = tx.update(byteArrayOf(type.toByte())) ?: EMPTY
        val rest = tx.doFinal(data)
        output.write(header)
        output.write(first)
        output.write(rest)
        output.flush()
    }

    /** Il prossimo pacchetto; da un thread solo. */
    fun read(): Frame {
        val size = input.readInt()
        if (size <= TAG || size > MAX_FRAME + 1 + TAG) throw IOException("pacchetto di $size byte")
        val body = ByteArray(size).also { input.readFully(it) }
        rx.init(Cipher.DECRYPT_MODE, rxKey, GCMParameterSpec(TAG * 8, nonce(rxCount++)))
        rx.updateAAD(ByteBuffer.allocate(4).putInt(size).array())
        val plain = rx.doFinal(body)
        return Frame(plain[0].toInt() and 0xff, plain.copyOfRange(1, plain.size))
    }

    private fun nonce(count: Long) = ByteBuffer.allocate(12).putInt(0).putLong(count).array()

    companion object {
        const val VIDEO_CONFIG = 1
        const val VIDEO = 2
        const val VIDEO_KEY = 3
        const val AUDIO = 4
        const val PING = 5
        const val BYE = 6
        /** Dall'auto: serve un fotogramma intero (schermata appena aperta o immagine persa). */
        const val WANT_KEY = 7
        private const val FINISHED = 8

        private const val GCM = "AES/GCM/NoPadding"
        private const val TAG = 16
        private const val MAX_FRAME = 4 shl 20
        private const val MAX_NAME = 40
        private val EMPTY = ByteArray(0)
        private val MAGIC = "OBXMIR01".toByteArray()
        private val SENDER = "openboxauto mirror sender".toByteArray()
        private val CAR = "openboxauto mirror car".toByteArray()
        private const val MODE_PAIR = 0
        private const val MODE_KNOWN = 1

        /** Dal telefono che trasmette. [askCode]: il codice letto sullo schermo dell'auto, null se si rinuncia. */
        fun connect(
            input: InputStream, output: OutputStream, me: MirrorId, keys: MirrorKeys, askCode: (carName: String) -> String?,
        ): MirrorLink {
            val i = DataInputStream(input)
            val o = DataOutputStream(output)
            val mine = hello(me, false)
            o.write(mine); o.flush()
            val theirs = readHello(i)
            val key = keys.get(theirs.who.key).takeIf { theirs.known }
            val mode = if (key != null) MODE_KNOWN else MODE_PAIR
            o.write(mode); o.flush()
            val psk = key ?: run {
                val code = askCode(theirs.who.name) ?: throw NoCode()
                val spake = Spake2(true, SENDER, CAR)
                o.write(spake.generateMessage(code.toByteArray())); o.flush()
                val msg = ByteArray(32).also { i.readFully(it) }
                AdbPairing.hkdfSha256(spake.processMessage(msg), "mirror pair".toByteArray(), 32)
            }
            val link = link(i, o, psk, transcript(mine, theirs.raw, mode), true, theirs.who)
            link.send(FINISHED)
            try {
                if (link.read().type != FINISHED) throw IOException("risposta inattesa")
            } catch (e: Exception) {
                // L'auto chiude appena vede che la chiave non torna.
                if (e !is EOFException && e !is AEADBadTagException && e !is java.net.SocketException) throw e
                if (mode == MODE_PAIR) throw WrongCode()
                keys.remove(theirs.who.key)
                throw KeyLost()
            }
            if (mode == MODE_PAIR) keys.put(theirs.who.key, theirs.who.name, psk)
            return link
        }

        /** Dal telefono in auto. [code]: mostra un codice nuovo e lo restituisce; null se adesso non si puo' abbinare. */
        fun accept(
            input: InputStream, output: OutputStream, me: MirrorId, keys: MirrorKeys, code: (peerName: String) -> String?,
        ): MirrorLink {
            val i = DataInputStream(input)
            val o = DataOutputStream(output)
            val theirs = readHello(i)
            val key = keys.get(theirs.who.key)
            val mine = hello(me, key != null)
            o.write(mine); o.flush()
            val mode = i.readUnsignedByte()
            val psk = when {
                mode == MODE_KNOWN && key != null -> key
                mode != MODE_PAIR -> throw NotMirror()
                else -> {
                    val shown = code(theirs.who.name) ?: throw NoCode()
                    val spake = Spake2(false, CAR, SENDER)
                    val msg = ByteArray(32).also { i.readFully(it) }
                    o.write(spake.generateMessage(shown.toByteArray())); o.flush()
                    AdbPairing.hkdfSha256(spake.processMessage(msg), "mirror pair".toByteArray(), 32)
                }
            }
            val link = link(i, o, psk, transcript(theirs.raw, mine, mode), false, theirs.who)
            try {
                if (link.read().type != FINISHED) throw IOException("risposta inattesa")
            } catch (e: AEADBadTagException) {
                throw if (mode == MODE_PAIR) WrongCode() else KeyLost()
            }
            if (mode == MODE_PAIR) keys.put(theirs.who.key, theirs.who.name, psk)
            link.send(FINISHED)
            return link
        }

        /** Sei cifre a caso. */
        fun newCode(random: SecureRandom = SecureRandom()): String = "%06d".format(java.util.Locale.ROOT, random.nextInt(1_000_000))

        private class Hello(val who: MirrorId, val known: Boolean, val raw: ByteArray)

        private fun hello(me: MirrorId, known: Boolean): ByteArray {
            val name = cleanName(me.name).toByteArray()
            return ByteBuffer.allocate(MAGIC.size + 16 + 32 + 2 + name.size)
                .put(MAGIC).put(me.id).put(ByteArray(32).also { SecureRandom().nextBytes(it) })
                .put(if (known) 1 else 0).put(name.size.toByte()).put(name).array()
        }

        private fun readHello(i: DataInputStream): Hello {
            val head = ByteArray(MAGIC.size + 16 + 32 + 2).also { i.readFully(it) }
            if (!head.copyOf(MAGIC.size).contentEquals(MAGIC)) throw NotMirror()
            val name = ByteArray(head.last().toInt() and 0xff).also { i.readFully(it) }
            val id = head.copyOfRange(MAGIC.size, MAGIC.size + 16)
            return Hello(MirrorId(id, cleanName(String(name))), head[head.size - 2].toInt() == 1, head + name)
        }

        /** Il nome viene dalla rete e finisce sullo schermo: corto e senza caratteri di controllo. */
        internal fun cleanName(s: String): String {
            val t = s.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }.trim().take(MAX_NAME)
            return t.ifEmpty { "?" }
        }

        private fun transcript(sender: ByteArray, car: ByteArray, mode: Int): ByteArray =
            MessageDigest.getInstance("SHA-256").run { update(sender); update(car); update(mode.toByte()); digest() }

        private fun link(
            i: DataInputStream, o: DataOutputStream, psk: ByteArray, transcript: ByteArray, sender: Boolean, peer: MirrorId,
        ): MirrorLink {
            fun key(label: String) = SecretKeySpec(AdbPairing.hkdfSha256(psk, label.toByteArray() + transcript, 32), "AES")
            val toCar = key("mirror to car ")
            val toSender = key("mirror to sender ")
            return MirrorLink(i, o, if (sender) toCar else toSender, if (sender) toSender else toCar, peer)
        }
    }
}
