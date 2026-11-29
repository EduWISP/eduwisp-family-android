// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PIN del familiare, salvato solo come hash PBKDF2 con sale. */
object Pin {
    private const val GIRI = 120_000
    const val MIN = 4
    const val MAX = 8

    fun valido(pin: String) = pin.length in MIN..MAX && pin.all { it.isDigit() }

    fun hash(pin: String, sale: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }): String {
        val b64 = Base64.getEncoder()
        return b64.encodeToString(sale) + ":" + b64.encodeToString(deriva(pin, sale))
    }

    fun verifica(pin: String, salvato: String?): Boolean {
        val (sale, atteso) = salvato?.split(":")?.takeIf { it.size == 2 } ?: return false
        val d = Base64.getDecoder()
        return try {
            MessageDigest.isEqual(deriva(pin, d.decode(sale)), d.decode(atteso))
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    private fun deriva(pin: String, sale: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), sale, GIRI, 256)).encoded
}
