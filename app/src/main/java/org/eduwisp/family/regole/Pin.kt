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

    /** PBKDF2-HMAC-SHA256 (RFC 8018) per un blocco da 256 bit: stesso risultato della versione di sistema. */
    internal fun derivaConHmac(pin: String, sale: ByteArray, giri: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(pin.toByteArray(Charsets.UTF_8), "HmacSHA256")) }
        var u = mac.doFinal(sale + byteArrayOf(0, 0, 0, 1))
        val esito = u.copyOf()
        repeat(giri - 1) {
            u = mac.doFinal(u)
            for (i in esito.indices) esito[i] = (esito[i].toInt() xor u[i].toInt()).toByte()
        }
        return esito
    }
}
