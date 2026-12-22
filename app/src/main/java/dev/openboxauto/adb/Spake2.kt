package dev.openboxauto.adb

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * SPAKE2 su Ed25519 compatibile con quello di BoringSSL (crypto/curve25519/spake25519.cc), che
 * adbd usa per l'accoppiamento con codice del Debug wireless. Scritto in Kotlin con BigInteger:
 * nessuna libreria nativa. Si usa una volta per accoppiamento, quindi la velocita' non conta.
 *
 * Passi, come in BoringSSL:
 * - chiave privata: 64 byte casuali ridotti modulo l e moltiplicati per 8 (il cofattore);
 * - scalare della password: SHA-512 della password ridotto modulo l, poi portato a un multiplo
 *   di 8 aggiungendo l, 2l e 4l secondo i bit bassi (il "password scalar hack" di BoringSSL,
 *   necessario perche' M ed N non stanno nel sottogruppo di ordine primo);
 * - messaggio: P* = k·G + s·M per Alice (il client), s·N per Bob;
 * - chiave: SHA-512 di nomi, messaggi, punto condiviso k·(Q* − s·N) e hash della password,
 *   ognuno preceduto dalla lunghezza su 8 byte little-endian.
 */
class Spake2(
    private val alice: Boolean,
    private val myName: ByteArray,
    private val theirName: ByteArray,
    private val random: SecureRandom = SecureRandom(),
) {
    private var privateKey = BigInteger.ZERO
    private var passwordScalar = BigInteger.ZERO
    private var passwordHash = ByteArray(0)
    private var myMsg = ByteArray(0)

    fun generateMessage(password: ByteArray): ByteArray {
        val r = ByteArray(64).also { random.nextBytes(it) }
        privateKey = leInt(r).mod(L).shiftLeft(3)
        val p = G.mul(privateKey)

        passwordHash = MessageDigest.getInstance("SHA-512").digest(password)
        var s = leInt(passwordHash).mod(L)
        var order = L
        for (bit in 0..2) {
            if (s.testBit(bit)) s = s.add(order)
            order = order.shiftLeft(1)
        }
        check(s.mod(EIGHT).signum() == 0)
        passwordScalar = s

        val mask = (if (alice) M else N).mul(s)
        myMsg = p.add(mask).encode()
        return myMsg
    }

    /** Chiave condivisa di 64 byte; eccezione se il messaggio dell'altro non e' un punto valido. */
    fun processMessage(theirMsg: ByteArray): ByteArray {
        require(theirMsg.size == 32) { "messaggio SPAKE2 di ${theirMsg.size} byte" }
        val q = Point.decode(theirMsg) ?: throw IllegalArgumentException("punto SPAKE2 non valido")
        val peersMask = (if (alice) N else M).mul(passwordScalar)
        val shared = q.add(peersMask.negate()).mul(privateKey).encode()

        val sha = MessageDigest.getInstance("SHA-512")
        fun put(b: ByteArray) {
            val len = ByteArray(8)
            var n = b.size.toLong()
            for (i in 0 until 8) { len[i] = (n and 0xff).toByte(); n = n ushr 8 }
            sha.update(len)
            sha.update(b)
        }
        if (alice) {
            put(myName); put(theirName); put(myMsg); put(theirMsg)
        } else {
            put(theirName); put(myName); put(theirMsg); put(myMsg)
        }
        put(shared)
        put(passwordHash)
        return sha.digest()
    }

    /** Punto di Ed25519 in coordinate estese (X:Y:Z:T), x = X/Z, y = Y/Z, x·y = T/Z. */
    class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger) {

        fun add(o: Point): Point {
            val a = y.subtract(x).multiply(o.y.subtract(o.x)).mod(P)
            val b = y.add(x).multiply(o.y.add(o.x)).mod(P)
            val c = t.multiply(D2).multiply(o.t).mod(P)
            val d = z.multiply(TWO).multiply(o.z).mod(P)
            val e = b.subtract(a)
            val f = d.subtract(c)
            val g = d.add(c)
            val h = b.add(a)
            return Point(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P))
        }

        fun negate() = Point(P.subtract(x).mod(P), y, z, P.subtract(t).mod(P))

        /** Moltiplicazione per un intero non negativo qualsiasi (anche maggiore di l). */
        fun mul(k: BigInteger): Point {
            var r = IDENTITY
            for (i in k.bitLength() - 1 downTo 0) {
                r = r.add(r)
                if (k.testBit(i)) r = r.add(this)
            }
            return r
        }

        fun encode(): ByteArray {
            val zi = z.modInverse(P)
            val ax = x.multiply(zi).mod(P)
            val ay = y.multiply(zi).mod(P)
            val v = if (ax.testBit(0)) ay.setBit(255) else ay
            return leBytes(v, 32)
        }

        companion object {
            fun affine(x: BigInteger, y: BigInteger) = Point(x, y, BigInteger.ONE, x.multiply(y).mod(P))

            /** Decodifica come RFC 8032 (e ge_frombytes_vartime di BoringSSL); null se non e' un punto. */
            fun decode(b: ByteArray): Point? {
                if (b.size != 32) return null
                val sign = (b[31].toInt() ushr 7) and 1
                val y = leInt(b).clearBit(255)
                if (y >= P) return null
                val y2 = y.multiply(y).mod(P)
                val u = y2.subtract(BigInteger.ONE).mod(P)
                val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
                val x2 = u.multiply(v.modInverse(P)).mod(P)
                var x = x2.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P)
                if (x.multiply(x).subtract(x2).mod(P).signum() != 0) x = x.multiply(SQRT_M1).mod(P)
                if (x.multiply(x).subtract(x2).mod(P).signum() != 0) return null
                if (x.signum() == 0 && sign == 1) return null
                if (x.testBit(0) != (sign == 1)) x = P.subtract(x)
                return affine(x, y)
            }
        }
    }

    companion object {
        private val TWO = BigInteger.valueOf(2)
        private val EIGHT = BigInteger.valueOf(8)
        val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
        val L: BigInteger = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
        private val D: BigInteger = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
        private val D2: BigInteger = D.multiply(TWO).mod(P)
        private val SQRT_M1: BigInteger = TWO.modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
        private val IDENTITY = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

        /** Punto base di Ed25519 (y = 4/5). */
        val G: Point = Point.decode(hex("5866666666666666666666666666666666666666666666666666666666666666"))!!

        /**
         * Punti M ed N di BoringSSL: il primo SHA-256 decodificabile di
         * "edwards25519 point generation seed (M)" / "(N)" (ricalcolati e confrontati con il
         * commento di spake25519.cc).
         */
        val M: Point = Point.decode(hex("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"))!!
        val N: Point = Point.decode(hex("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"))!!

        fun leInt(b: ByteArray): BigInteger = BigInteger(1, b.reversedArray())

        fun leBytes(v: BigInteger, size: Int): ByteArray {
            val be = v.toByteArray()
            val out = ByteArray(size)
            for (i in 0 until size) {
                val j = be.size - 1 - i
                if (j >= 0) out[i] = be[j]
            }
            return out
        }

        fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
