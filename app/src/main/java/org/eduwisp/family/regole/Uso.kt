// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

/** Evento di UsageStatsManager ridotto all'essenziale. */
data class Evento(val pacchetto: String, val tipo: Tipo, val tempoMs: Long) {
    enum class Tipo { IN_PRIMO_PIANO, IN_SECONDO_PIANO, SCHERMO_SPENTO }
}

/** Tempo in primo piano per app, calcolato dagli eventi del giorno (funzione pura). */
object Uso {
    fun secondi(eventi: List<Evento>, inizioMs: Long, fineMs: Long): Map<String, Long> {
        val ms = HashMap<String, Long>()
        var attuale: String? = null
        var dal = inizioMs
        fun chiudi(t: Long) {
            attuale?.let { ms[it] = (ms[it] ?: 0) + (t - dal).coerceAtLeast(0) }
            attuale = null
        }
        for (e in eventi.sortedBy { it.tempoMs }) {
            val t = e.tempoMs.coerceIn(inizioMs, fineMs)
            when (e.tipo) {
                Evento.Tipo.IN_PRIMO_PIANO -> if (attuale != e.pacchetto) {
                    chiudi(t)
                    attuale = e.pacchetto
                    dal = t
                }
                Evento.Tipo.IN_SECONDO_PIANO -> if (attuale == e.pacchetto) chiudi(t)
                Evento.Tipo.SCHERMO_SPENTO -> chiudi(t)
            }
        }
        chiudi(fineMs)
        return ms.mapValues { it.value / 1000 }.filterValues { it > 0 }
    }
}
