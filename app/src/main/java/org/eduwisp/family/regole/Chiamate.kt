// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

/** Persona che il figlio può sempre chiamare: la sceglie un familiare. */
data class Contatto(val nome: String, val numero: String)

/**
 * Decide se una chiamata in uscita può partire (ADR-0029). Funzione pura.
 *
 * Le emergenze passano sempre, qualunque cosa dica il server: l'elenco è qui dentro. Nel dubbio
 * la chiamata parte.
 */
object Chiamate {
    /** Emergenze e aiuto: forze dell'ordine, soccorso, minori, violenza, mare, ambiente. */
    val EMERGENZE = setOf(
        "112", "113", "115", "117", "118", "114", "19696", "1522", "1530", "1515",
        "116000", "116111", "116117", "911", "999",
    )

    /** Numero confrontabile: senza spazi, senza prefisso «nascondi numero» e senza +39. */
    fun normale(numero: String): String {
        val pulito = numero.filter { it.isDigit() || it in "+*#" }
            .removePrefix("*31#").removePrefix("#31#")
        val internazionale = if (pulito.startsWith("00")) "+" + pulito.drop(2) else pulito
        return internazionale.removePrefix("+39")
    }

    fun puoPartire(numero: String, regole: Regole, emergenzaDelTelefono: Boolean = false): Boolean {
        if (!regole.bloccaChiamate || emergenzaDelTelefono) return true
        val n = normale(numero)
        // Vuoto o codice dell'operatore (*123#): non è una telefonata a una persona.
        if (n.isEmpty() || (n.first() in "*#" && n.last() == '#')) return true
        return n in EMERGENZE || regole.numeriConsentiti.any { normale(it.numero) == n }
    }
}
