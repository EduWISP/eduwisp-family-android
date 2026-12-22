// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

import java.io.ByteArrayOutputStream

/** Domanda di una richiesta DNS: nome, tipo e dove finisce la sezione delle domande. */
data class Domanda(val id: Int, val nome: String, val tipo: Int, val fine: Int)

/**
 * Il minimo del protocollo DNS (RFC 1035) per il filtro: leggere la domanda e costruire le
 * risposte «inesistente», «vuota» e la ricerca sicura. Il resto passa intatto al server DNS
 * della rete.
 */
object Dns {
    const val A = 1
    const val CNAME = 5
    const val AAAA = 28
    private const val TTL = 300

    /** La prima domanda, o null se il pacchetto non è una richiesta valida. */
    fun domanda(p: ByteArray, lun: Int = p.size): Domanda? {
        if (lun < 17) return null
        if (p[2].toInt() and 0x80 != 0) return null // è una risposta
        if (u16(p, 4) < 1) return null
        val parti = mutableListOf<String>()
        var i = 12
        while (true) {
            if (i >= lun) return null
            val l = p[i].toInt() and 0xff
            if (l == 0) break
            if (l > 63 || i + 1 + l > lun) return null // niente compressione nella domanda
            parti += String(p, i + 1, l, Charsets.US_ASCII)
            i += 1 + l
        }
        i++
        if (i + 4 > lun) return null
        return Domanda(u16(p, 0), parti.joinToString("."), u16(p, i), i + 4)
    }

    /** Risposta con [rcode] (3 = nome inesistente, 0 = nessun dato) e nessun record. */
    fun risposta(richiesta: ByteArray, d: Domanda, rcode: Int): ByteArray {
        val r = richiesta.copyOf(d.fine)
        r[2] = (0x80 or (richiesta[2].toInt() and 0x01)).toByte() // QR, RD come nella domanda
        r[3] = (0x80 or rcode).toByte() // RA
        r[4] = 0; r[5] = 1
        for (k in 6..11) r[k] = 0
        return r
    }

    /** Richiesta per [nome] con lo stesso id e tipo: serve a chiedere l'indirizzo di `verso`. */
    fun richiesta(id: Int, nome: String, tipo: Int): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(byteArrayOf((id shr 8).toByte(), id.toByte(), 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
        scriviNome(o, nome)
        o.write(byteArrayOf((tipo shr 8).toByte(), tipo.toByte(), 0, 1))
        return o.toByteArray()
    }

    /** Indirizzi (A o AAAA) nella risposta del server: dati grezzi di 4 o 16 byte. */
    fun indirizzi(p: ByteArray, lun: Int, tipo: Int): List<ByteArray> {
        val d = rispostaDomanda(p, lun) ?: return emptyList()
        val n = u16(p, 6)
        var i = d
        val fuori = mutableListOf<ByteArray>()
        repeat(n) {
            i = saltaNome(p, i, lun) ?: return fuori
            if (i + 10 > lun) return fuori
            val t = u16(p, i)
            val dl = u16(p, i + 8)
            i += 10
            if (i + dl > lun) return fuori
            if (t == tipo && (dl == 4 || dl == 16)) fuori += p.copyOfRange(i, i + dl)
            i += dl
        }
        return fuori
    }

    /** Ricerca sicura: «nome è un alias di verso», più gli indirizzi di verso. */
    fun alias(richiesta: ByteArray, d: Domanda, verso: String, indirizzi: List<ByteArray>): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(risposta(richiesta, d, 0))
        // Nome della domanda per puntatore (offset 12), poi il CNAME e gli indirizzi.
        o.write(byteArrayOf(0xc0.toByte(), 12))
        o.write(intestazione(CNAME))
        val nomeVerso = ByteArrayOutputStream().also { scriviNome(it, verso) }.toByteArray()
        o.write(byteArrayOf((nomeVerso.size shr 8).toByte(), nomeVerso.size.toByte()))
        val posVerso = o.size()
        o.write(nomeVerso)
        for (ip in indirizzi) {
            o.write(byteArrayOf((0xc0 or (posVerso shr 8)).toByte(), posVerso.toByte()))
            o.write(intestazione(if (ip.size == 4) A else AAAA))
            o.write(byteArrayOf(0, ip.size.toByte()))
            o.write(ip)
        }
        val r = o.toByteArray()
        val n = 1 + indirizzi.size
        r[6] = (n shr 8).toByte(); r[7] = n.toByte()
        return r
    }

    private fun intestazione(tipo: Int) = byteArrayOf(
        (tipo shr 8).toByte(), tipo.toByte(), 0, 1,
        (TTL shr 24).toByte(), (TTL shr 16).toByte(), (TTL shr 8).toByte(), TTL.toByte(),
    )

    private fun scriviNome(o: ByteArrayOutputStream, nome: String) {
        for (parte in nome.trimEnd('.').split('.')) {
            val b = parte.toByteArray(Charsets.US_ASCII)
            o.write(b.size)
            o.write(b)
        }
        o.write(0)
    }

    private fun rispostaDomanda(p: ByteArray, lun: Int): Int? {
        if (lun < 12) return null
        var i = 12
        repeat(u16(p, 4)) { i = (saltaNome(p, i, lun) ?: return null) + 4 }
        return i
    }

    private fun saltaNome(p: ByteArray, inizio: Int, lun: Int): Int? {
        var i = inizio
        while (i < lun) {
            val l = p[i].toInt() and 0xff
            if (l == 0) return i + 1
            if (l and 0xc0 == 0xc0) return i + 2
            i += 1 + l
        }
        return null
    }

    fun u16(p: ByteArray, i: Int) = ((p[i].toInt() and 0xff) shl 8) or (p[i + 1].toInt() and 0xff)
}
