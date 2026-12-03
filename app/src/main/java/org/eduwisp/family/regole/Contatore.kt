// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

import java.time.LocalDate

/**
 * Tempo in primo piano per app, solo di oggi (logica pura). [passaA] si chiama quando cambia l'app,
 * quando si spegne lo schermo (null) e periodicamente. [orologio] scorre sempre in avanti.
 */
class Contatore(var giorno: LocalDate, iniziali: Map<String, Long> = emptyMap()) {
    private val ms = HashMap(iniziali)
    private var attuale: String? = null
    private var dal = 0L

    /** [daMezzanotte]: millisecondi trascorsi oggi, per dividere il tempo a cavallo della notte. */
    fun passaA(pacchetto: String?, orologio: Long, oggi: LocalDate, daMezzanotte: Long) {
        var trascorso = (orologio - dal).coerceAtLeast(0)
        if (oggi != giorno) {
            ms.clear()
            giorno = oggi
            trascorso = trascorso.coerceAtMost(daMezzanotte)
        }
        attuale?.let { ms[it] = (ms[it] ?: 0) + trascorso }
        attuale = pacchetto
        dal = orologio
    }

    val inCorso: String? get() = attuale

    fun millisecondi(): Map<String, Long> = ms.toMap()

    fun secondi(): Map<String, Long> = ms.mapValues { it.value / 1000 }.filterValues { it > 0 }
}
