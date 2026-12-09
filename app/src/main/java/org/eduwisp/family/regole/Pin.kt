// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * PIN del familiare, salvato solo come hash PBKDF2-SHA256 con sale (ADR-0025).
 *
 * Formato `v2:<giri>:<sale>:<hash>`. Il formato vecchio (`<sale>:<hash>`, 120.000 giri) si
 * verifica ancora; [daAggiornare] dice di ricalcolarlo con i parametri nuovi.
 */
object Pin {
    /** OWASP 2023 per PBKDF2-HMAC-SHA256. */
    const val GIRI = 600_000
    private const val GIRI_V1 = 120_000
    const val MIN = 6
    const val MAX = 12

    fun valido(pin: String) = pin.length in MIN..MAX && pin.all { it.isDigit() }

    /** Banali da indovinare: tutte uguali o in fila (123456, 987654). */
    fun banale(pin: String): Boolean {
        if (pin.toSet().size == 1) return true
        val passi = pin.zipWithNext { a, b -> b - a }.toSet()
        return passi == setOf(1) || passi == setOf(-1)
    }

    fun hash(pin: String, sale: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }, giri: Int = GIRI): String {
        val b64 = Base64.getEncoder()
        return "v2:$giri:" + b64.encodeToString(sale) + ":" + b64.encodeToString(deriva(pin, sale, giri))
    }

    fun verifica(pin: String, salvato: String?): Boolean {
        val parti = salvato?.split(":") ?: return false
        val d = Base64.getDecoder()
        return try {
            when {
                parti.size == 4 && parti[0] == "v2" ->
                    MessageDigest.isEqual(deriva(pin, d.decode(parti[2]), parti[1].toInt()), d.decode(parti[3]))
                parti.size == 2 -> MessageDigest.isEqual(deriva(pin, d.decode(parti[0]), GIRI_V1), d.decode(parti[1]))
                else -> false
            }
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    fun daAggiornare(salvato: String?) = salvato != null && !salvato.startsWith("v2:$GIRI:")

    private fun deriva(pin: String, sale: ByteArray, giri: Int): ByteArray {
        val fabbrica = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        } catch (e: NoSuchAlgorithmException) {
            return derivaConHmac(pin, sale, giri) // Android 7: c'è solo HMAC-SHA256
        }
        return fabbrica.generateSecret(PBEKeySpec(pin.toCharArray(), sale, giri, 256)).encoded
    }

    /**
     * PBKDF2-HMAC-SHA256 (RFC 8018) per un blocco da 256 bit: stesso risultato della versione di sistema.
     *
     * Serve su Android 7, che non ha PBKDF2WithHmacSHA256. Gli stati iniziali di HMAC (chiave con ipad e
     * opad) si calcolano una volta sola e ogni giro costa due compressioni SHA-256, senza allocazioni né
     * chiamate native: molto più veloce che richiamare `Mac.doFinal` 600.000 volte.
     */
    internal fun derivaConHmac(pin: String, sale: ByteArray, giri: Int): ByteArray {
        var chiave = pin.toByteArray(Charsets.UTF_8)
        if (chiave.size > 64) chiave = MessageDigest.getInstance("SHA-256").digest(chiave)
        val blocco = IntArray(16)
        val w = IntArray(64)
        fun statoCon(pad: Int): IntArray {
            for (k in 0 until 16) {
                var v = 0
                for (b in 0 until 4) {
                    val idx = k * 4 + b
                    val byte = (if (idx < chiave.size) chiave[idx].toInt() and 0xff else 0) xor pad
                    v = (v shl 8) or byte
                }
                blocco[k] = v
            }
            return H0.copyOf().also { comprimi(it, blocco, w) }
        }
        val interno = statoCon(0x36)
        val esterno = statoCon(0x5c)

        // Primo giro con il MAC di sistema (sale || INT(1)), poi i giri veloci su interi.
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(pin.toByteArray(Charsets.UTF_8), "HmacSHA256")) }
        val u1 = mac.doFinal(sale + byteArrayOf(0, 0, 0, 1))
        val u = IntArray(8) { k -> ((u1[k * 4].toInt() and 0xff) shl 24) or ((u1[k * 4 + 1].toInt() and 0xff) shl 16) or ((u1[k * 4 + 2].toInt() and 0xff) shl 8) or (u1[k * 4 + 3].toInt() and 0xff) }
        val esito = u.copyOf()
        val stato = IntArray(8)
        repeat(giri - 1) {
            // Messaggio di 32 byte dopo un blocco già compresso: lunghezza totale 96 byte = 768 bit.
            for (k in 0 until 8) blocco[k] = u[k]
            blocco[8] = Int.MIN_VALUE
            for (k in 9 until 15) blocco[k] = 0
            blocco[15] = 768
            interno.copyInto(stato)
            comprimi(stato, blocco, w)
            for (k in 0 until 8) blocco[k] = stato[k]
            esterno.copyInto(stato)
            comprimi(stato, blocco, w)
            for (k in 0 until 8) {
                u[k] = stato[k]
                esito[k] = esito[k] xor stato[k]
            }
        }
        return ByteArray(32) { k -> (esito[k / 4] ushr (24 - 8 * (k % 4))).toByte() }
    }

    private val H0 = intArrayOf(
        0x6a09e667, -0x4498517b, 0x3c6ef372, -0x5ab00ac6, 0x510e527f, -0x64fa9774, 0x1f83d9ab, 0x5be0cd19,
    )

    private val K = intArrayOf(
        0x428a2f98, 0x71374491, -0x4a3f0431, -0x164a245b, 0x3956c25b, 0x59f111f1, -0x6dc07d5c, -0x54e3a12b,
        -0x27f85568, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, -0x7f214e02, -0x6423f959, -0x3e640e8c,
        -0x1b64963f, -0x1041b87a, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        -0x67c1aeae, -0x57ce3993, -0x4ffcd838, -0x40a68039, -0x391ff40d, -0x2a586eb9, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, -0x7e3d36d2, -0x6d8dd37b,
        -0x5d40175f, -0x57e599b5, -0x3db47490, -0x3893ae5d, -0x2e6d17e7, -0x2966f9dc, -0xbf1ca7b, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, -0x7b3787ec, -0x7338fdf8, -0x6f410006, -0x5baf9315, -0x41065c09, -0x398e870e,
    )

    /** Una compressione SHA-256 (FIPS 180-4) del blocco di 16 parole sullo stato [h]. */
    private fun comprimi(h: IntArray, blocco: IntArray, w: IntArray) {
        for (t in 0 until 16) w[t] = blocco[t]
        for (t in 16 until 64) {
            val x = w[t - 15]
            val y = w[t - 2]
            val s0 = Integer.rotateRight(x, 7) xor Integer.rotateRight(x, 18) xor (x ushr 3)
            val s1 = Integer.rotateRight(y, 17) xor Integer.rotateRight(y, 19) xor (y ushr 10)
            w[t] = w[t - 16] + s0 + w[t - 7] + s1
        }
        var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]
        var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
        for (t in 0 until 64) {
            val t1 = hh + (Integer.rotateRight(e, 6) xor Integer.rotateRight(e, 11) xor Integer.rotateRight(e, 25)) +
                ((e and f) xor (e.inv() and g)) + K[t] + w[t]
            val t2 = (Integer.rotateRight(a, 2) xor Integer.rotateRight(a, 13) xor Integer.rotateRight(a, 22)) +
                ((a and b) xor (a and c) xor (b and c))
            hh = g; g = f; f = e; e = d + t1
            d = c; c = b; b = a; a = t1 + t2
        }
        h[0] += a; h[1] += b; h[2] += c; h[3] += d
        h[4] += e; h[5] += f; h[6] += g; h[7] += hh
    }
}
