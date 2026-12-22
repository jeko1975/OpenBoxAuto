package dev.openboxauto.adb

import android.os.Build
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket

/**
 * Accoppiamento con codice del Debug wireless (Android 11+), lato client: lo stesso protocollo
 * di `adb pair` (adb/pairing_connection di AOSP).
 *
 * 1. TLS 1.3 verso la porta di accoppiamento; dal canale si esportano 64 byte
 *    (etichetta "adb-label\0") che si accodano al codice di 6 cifre: e' la password di SPAKE2,
 *    cosi' un intermediario TLS non puo' completare lo scambio.
 * 2. Scambio dei messaggi SPAKE2 (pacchetti con intestazione: versione 1, tipo, lunghezza BE).
 * 3. Dalla chiave di SPAKE2, HKDF-SHA256 → chiave AES-128-GCM; ognuno manda cifrata la propria
 *    PeerInfo (tipo 0 + chiave pubblica adb, 8192 byte). Se il codice e' sbagliato la PeerInfo
 *    dell'altro non si decifra.
 * Fatto questo adbd ricorda la nostra chiave e accetta le connessioni TLS firmate con essa.
 */
class AdbPairing(private val host: String, private val port: Int, private val key: AdbKey) {

    class WrongCodeException : Exception("codice di accoppiamento sbagliato")

    fun pair(code: String, name: String) {
        Socket().use { plain ->
            plain.connect(InetSocketAddress(host, port), 10_000)
            plain.soTimeout = 15_000
            plain.tcpNoDelay = true
            val ssl = key.sslContext.socketFactory.createSocket(plain, host, port, true) as SSLSocket
            ssl.use {
                ssl.startHandshake()
                val exported = TlsExport.exportKeyingMaterial(ssl, EXPORTED_LABEL, EXPORTED_SIZE)
                val input = DataInputStream(ssl.inputStream)
                val output = DataOutputStream(ssl.outputStream)

                val spake = Spake2(alice = true, myName = CLIENT_NAME, theirName = SERVER_NAME)
                writePacket(output, TYPE_SPAKE2, spake.generateMessage(code.toByteArray() + exported))
                val theirMsg = readPacket(input, TYPE_SPAKE2)
                val keyMaterial = try {
                    spake.processMessage(theirMsg)
                } catch (e: IllegalArgumentException) {
                    throw WrongCodeException()
                }
                val aesKey = hkdfSha256(keyMaterial, HKDF_INFO, 16)

                val peerInfo = ByteArray(PEER_INFO_SIZE)
                peerInfo[0] = PEER_RSA_PUB_KEY
                val pub = key.adbPublicKey(name)
                System.arraycopy(pub, 0, peerInfo, 1, minOf(pub.size, PEER_INFO_SIZE - 2))
                writePacket(output, TYPE_PEER_INFO, gcm(Cipher.ENCRYPT_MODE, aesKey, peerInfo))
                val theirs = readPacket(input, TYPE_PEER_INFO)
                try {
                    gcm(Cipher.DECRYPT_MODE, aesKey, theirs)
                } catch (e: AEADBadTagException) {
                    throw WrongCodeException()
                }
            }
        }
    }

    private fun writePacket(out: DataOutputStream, type: Int, payload: ByteArray) {
        out.writeByte(HEADER_VERSION)
        out.writeByte(type)
        out.writeInt(payload.size)
        out.write(payload)
        out.flush()
    }

    private fun readPacket(input: DataInputStream, type: Int): ByteArray {
        val version = input.readUnsignedByte()
        val t = input.readUnsignedByte()
        val size = input.readInt()
        if (version != HEADER_VERSION) throw IllegalStateException("versione di accoppiamento $version")
        if (t != type) throw IllegalStateException("pacchetto di tipo $t invece di $type")
        if (size <= 0 || size > MAX_PAYLOAD) throw IllegalStateException("pacchetto di $size byte")
        return ByteArray(size).also { input.readFully(it) }
    }

    /** Ogni verso parte dal numero di sequenza 0 e qui si manda un solo messaggio per verso. */
    private fun gcm(mode: Int, key: ByteArray, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, ByteArray(12)))
            doFinal(data)
        }

    companion object {
        private const val HEADER_VERSION = 1
        private const val TYPE_SPAKE2 = 0
        private const val TYPE_PEER_INFO = 1
        private const val PEER_INFO_SIZE = 8192
        private const val PEER_RSA_PUB_KEY: Byte = 0
        private const val MAX_PAYLOAD = 2 * PEER_INFO_SIZE
        private const val EXPORTED_LABEL = "adb-label\u0000"
        private const val EXPORTED_SIZE = 64
        private val CLIENT_NAME = "adb pair client\u0000".toByteArray()
        private val SERVER_NAME = "adb pair server\u0000".toByteArray()
        private val HKDF_INFO = "adb pairing_auth aes-128-gcm key".toByteArray()

        /** HKDF-SHA256 senza sale (RFC 5869: sale = 32 zeri), un solo blocco. */
        fun hkdfSha256(ikm: ByteArray, info: ByteArray, size: Int): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
            val prk = mac.doFinal(ikm)
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(info)
            mac.update(1)
            return mac.doFinal().copyOf(size)
        }

        val supported: Boolean get() = Build.VERSION.SDK_INT >= 30
    }
}

/**
 * Esportazione di materiale di chiave da una connessione TLS (RFC 5705/8446). Da Android 12 c'e'
 * l'API pubblica; su Android 11 si chiama lo stesso metodo di Conscrypt della piattaforma via
 * riflessione, togliendo prima il blocco delle API nascoste per quel solo pacchetto.
 */
object TlsExport {
    fun exportKeyingMaterial(socket: SSLSocket, label: String, size: Int): ByteArray {
        if (Build.VERSION.SDK_INT >= 31) {
            return android.net.ssl.SSLSockets.exportKeyingMaterial(socket, label, null, size)
                ?: throw IllegalStateException("exportKeyingMaterial ha restituito null")
        }
        val method = try {
            conscryptMethod()
        } catch (e: NoSuchMethodException) {
            // Bloccato dalle restrizioni sulle API nascoste: le togliamo per Conscrypt e riproviamo.
            dev.openboxauto.Diag.log("TLS: exportKeyingMaterial nascosto, uso l'esenzione per Conscrypt")
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Lcom/android/org/conscrypt/")
            conscryptMethod()
        }
        return method.invoke(null, socket, label, null, size) as ByteArray
    }

    private fun conscryptMethod() = Class.forName("com.android.org.conscrypt.Conscrypt")
        .getMethod("exportKeyingMaterial", SSLSocket::class.java,
            String::class.java, ByteArray::class.java, Int::class.javaPrimitiveType)
}
