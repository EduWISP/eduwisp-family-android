// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

/** Pacchetto UDP su IPv4 letto dall'interfaccia della VPN. */
data class Udp(val sorgente: ByteArray, val portaSorgente: Int, val destinazione: ByteArray, val portaDestinazione: Int, val dati: ByteArray)

/** Solo IPv4 e UDP: nella VPN entra unicamente il traffico verso il server DNS finto. */
object Ip {
    fun leggi(p: ByteArray, lun: Int): Udp? {
        if (lun < 28 || (p[0].toInt() ushr 4) != 4 || p[9].toInt() != 17) return null
        val ihl = (p[0].toInt() and 0x0f) * 4
        val totale = Dns.u16(p, 2)
        if (ihl < 20 || totale > lun || ihl + 8 > totale) return null
        // Frammenti: un DNS così grande non arriva qui.
        if (Dns.u16(p, 6) and 0x3fff != 0) return null
        val udpLun = Dns.u16(p, ihl + 4)
        if (udpLun < 8 || ihl + udpLun > totale) return null
        return Udp(
            p.copyOfRange(12, 16), Dns.u16(p, ihl), p.copyOfRange(16, 20), Dns.u16(p, ihl + 2),
            p.copyOfRange(ihl + 8, ihl + udpLun),
        )
    }

    /** Risposta a [u]: sorgente e destinazione scambiate. Checksum UDP a zero (lecito su IPv4). */
    fun risposta(u: Udp, dati: ByteArray): ByteArray {
        val totale = 28 + dati.size
        val p = ByteArray(totale)
        p[0] = 0x45
        p[2] = (totale shr 8).toByte(); p[3] = totale.toByte()
        p[6] = 0x40 // non frammentare
        p[8] = 64
        p[9] = 17
        u.destinazione.copyInto(p, 12)
        u.sorgente.copyInto(p, 16)
        val c = checksum(p, 0, 20)
        p[10] = (c shr 8).toByte(); p[11] = c.toByte()
        p[20] = (u.portaDestinazione shr 8).toByte(); p[21] = u.portaDestinazione.toByte()
        p[22] = (u.portaSorgente shr 8).toByte(); p[23] = u.portaSorgente.toByte()
        val ul = 8 + dati.size
        p[24] = (ul shr 8).toByte(); p[25] = ul.toByte()
        dati.copyInto(p, 28)
        return p
    }

    fun checksum(p: ByteArray, da: Int, lun: Int): Int {
        var s = 0L
        var i = da
        while (i < da + lun - 1) {
            s += Dns.u16(p, i)
            i += 2
        }
        if (lun % 2 == 1) s += (p[da + lun - 1].toInt() and 0xff) shl 8
        while (s ushr 16 != 0L) s = (s and 0xffff) + (s ushr 16)
        return (s.inv() and 0xffff).toInt()
    }
}
