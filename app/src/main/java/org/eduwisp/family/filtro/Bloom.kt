// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Filtro di Bloom di una categoria, nel formato di eduwisp-family (`filtro_web.py`):
 * `h = sha256(nome)`, `h1` e `h2` i primi due blocchi di 8 byte (big-endian, senza segno),
 * l'i-esimo bit è `(h1 + i·h2) mod m`, il bit `j` sta nel byte `j / 8` in posizione `j % 8`.
 * I bit restano nel file (mappato in memoria), non nell'heap dell'app.
 */
class Bloom(private val bit: ByteBuffer, private val m: Long, private val k: Int) {
    fun contiene(nome: String): Boolean {
        val h = MessageDigest.getInstance("SHA-256").digest(nome.toByteArray(Charsets.US_ASCII))
        val h1 = ByteBuffer.wrap(h, 0, 8).long
        val h2 = ByteBuffer.wrap(h, 8, 8).long
        // (h1 + i·h2) mod m senza traboccare: si riduce prima ogni termine.
        val a = java.lang.Long.remainderUnsigned(h1, m)
        val b = java.lang.Long.remainderUnsigned(h2, m)
        for (i in 0 until k) {
            val j = (a + (i.toLong() * b) % m) % m
            val byte = bit.get((j ushr 3).toInt()).toInt()
            if (byte and (1 shl (j and 7).toInt()) == 0) return false
        }
        return true
    }
}
