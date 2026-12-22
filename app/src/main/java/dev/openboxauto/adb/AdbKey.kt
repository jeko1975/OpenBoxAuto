package dev.openboxauto.adb

import android.content.Context
import android.util.Base64
import dev.openboxauto.Diag
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/**
 * Chiave RSA 2048 con cui OpenBoxAuto si presenta ad adbd, come la chiave ~/.android/adbkey del
 * PC. Si crea alla prima necessita' e resta nella cartella privata dell'app esclusa dai backup
 * (noBackupFilesDir; allowBackup e' comunque spento): chi la possiede ha la shell del telefono
 * finche' il Debug wireless e' acceso, quindi non esce mai dall'app.
 *
 * Per TLS serve anche un certificato: lo costruiamo a mano (DER minimo autofirmato), perche'
 * adbd guarda solo la chiave pubblica.
 */
class AdbKey private constructor(
    val privateKey: PrivateKey,
    val publicKey: RSAPublicKey,
) {
    val certificate: X509Certificate by lazy { selfSignedCertificate() }

    /** Contesto TLS 1.3: presenta sempre il nostro certificato e accetta quello di adbd. */
    val sslContext: SSLContext by lazy {
        SSLContext.getInstance("TLSv1.3").apply {
            init(arrayOf(KeyManager()), arrayOf(TrustAll()), SecureRandom())
        }
    }

    /**
     * Chiave pubblica nel formato di adb (struttura RSAPublicKey di libcrypto_utils in base64,
     * poi spazio e nome): e' quella che compare in «Dispositivi accoppiati».
     */
    fun adbPublicKey(name: String): ByteArray {
        val n = publicKey.modulus
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = r32.subtract(n.mod(r32).modInverse(r32)).toLong().toInt()
        val rr = BigInteger.ONE.shiftLeft(4096).mod(n)
        val buf = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(MODULUS_WORDS)
        buf.putInt(n0inv)
        buf.put(Spake2.leBytes(n, 256))
        buf.put(Spake2.leBytes(rr, 256))
        buf.putInt(publicKey.publicExponent.toInt())
        val b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP)
        return "$b64 $name".toByteArray(Charsets.UTF_8)
    }

    private fun selfSignedCertificate(): X509Certificate {
        val sigAlg = seq(oid(SHA256_WITH_RSA), byteArrayOf(0x05, 0x00))
        val name = seq(der(0x31, seq(oid(COMMON_NAME), der(0x0c, "OpenBoxAuto".toByteArray()))))
        val tbs = seq(
            der(0xa0, der(0x02, byteArrayOf(2))), // v3
            der(0x02, byteArrayOf(1)),
            sigAlg,
            name,
            seq(der(0x17, "200101000000Z".toByteArray()), der(0x17, "491231235959Z".toByteArray())),
            name,
            publicKey.encoded,
        )
        val sig = Signature.getInstance("SHA256withRSA").run {
            initSign(privateKey)
            update(tbs)
            sign()
        }
        val cert = seq(tbs, sigAlg, der(0x03, byteArrayOf(0) + sig))
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(cert)) as X509Certificate
    }

    private inner class KeyManager : X509ExtendedKeyManager() {
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        override fun getCertificateChain(alias: String?) = arrayOf(certificate)
        override fun getPrivateKey(alias: String?) = privateKey
    }

    /** adbd usa un certificato autofirmato: l'identita' la garantisce il codice di accoppiamento. */
    private class TrustAll : X509ExtendedTrustManager() {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {}
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        private const val FILE = "adbkey.pk8"
        private const val PUB_FILE = "adbkey.pub.der"
        private const val ALIAS = "openboxauto"
        private const val MODULUS_WORDS = 2048 / 32
        private val SHA256_WITH_RSA = intArrayOf(1, 2, 840, 113549, 1, 1, 11)
        private val COMMON_NAME = intArrayOf(2, 5, 4, 3)

        @Volatile private var cached: AdbKey? = null

        @Synchronized
        fun get(context: Context): AdbKey {
            cached?.let { return it }
            val privFile = File(context.noBackupFilesDir, FILE)
            val pubFile = File(context.noBackupFilesDir, PUB_FILE)
            val kf = KeyFactory.getInstance("RSA")
            if (privFile.exists() && pubFile.exists()) {
                try {
                    val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                    val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes())) as RSAPublicKey
                    return AdbKey(priv, pub).also { cached = it }
                } catch (t: Throwable) {
                    // Una chiave nuova vorrebbe dire rifare l'accoppiamento: lo diciamo nel registro.
                    Diag.error("lettura della chiave adb (se ne crea una nuova: va rifatto l'accoppiamento)", t)
                }
            }
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            write(pubFile, kp.public.encoded)
            write(privFile, kp.private.encoded)
            Diag.log("Chiave adb nuova creata")
            return AdbKey(kp.private, kp.public as RSAPublicKey).also { cached = it }
        }

        private fun write(file: File, bytes: ByteArray) {
            val tmp = File(file.path + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) throw java.io.IOException("salvataggio di ${file.name} non riuscito")
        }

        /** Esiste gia' una chiave (quindi forse un accoppiamento)? */
        fun exists(context: Context) = File(context.noBackupFilesDir, FILE).exists()

        // ---- DER minimo ----

        private fun der(tag: Int, content: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(tag)
            val n = content.size
            when {
                n < 0x80 -> out.write(n)
                n < 0x100 -> { out.write(0x81); out.write(n) }
                else -> { out.write(0x82); out.write(n ushr 8); out.write(n and 0xff) }
            }
            out.write(content)
            return out.toByteArray()
        }

        private fun seq(vararg parts: ByteArray) = der(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })

        private fun oid(arcs: IntArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(arcs[0] * 40 + arcs[1])
            for (a in arcs.drop(2)) {
                var v = a
                val tmp = ArrayList<Int>()
                tmp.add(v and 0x7f)
                v = v ushr 7
                while (v > 0) { tmp.add((v and 0x7f) or 0x80); v = v ushr 7 }
                tmp.reversed().forEach { out.write(it) }
            }
            return der(0x06, out.toByteArray())
        }
    }
}
