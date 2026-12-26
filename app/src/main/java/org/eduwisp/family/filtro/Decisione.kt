// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

/** Cosa fare con una richiesta DNS. */
sealed interface Decisione {
    data object Consenti : Decisione

    /** Sito bloccato: risposta «inesistente», notifica al figlio e avviso al genitore. */
    data class Blocca(val categoria: String) : Decisione

    /** Ricerca sicura: si risponde con l'indirizzo di [verso]. */
    data class Riscrivi(val verso: String) : Decisione

    /** Nome che deve risultare inesistente senza avvisi (DNS cifrato dei browser). */
    data object Inesistente : Decisione
}

/** Categoria usata per i siti bloccati a mano dal genitore. */
const val GENITORE = "genitore"

/** `a.b.esempio.it` → `a.b.esempio.it`, `b.esempio.it`, `esempio.it` (come sul server). */
fun dominiDi(nome: String): List<String> {
    val parti = nome.split('.')
    return (0 until parti.size - 1).map { parti.subList(it, parti.size).joinToString(".") }
}

fun normalizza(nome: String): String = nome.trim().trimEnd('.').lowercase()

/**
 * Decide su un nome, nell'ordine: DNS cifrato spento, ricerca sicura, siti consentiti dal
 * genitore, siti bloccati dal genitore, liste per categoria (anche i domini da cui dipende).
 */
fun decidi(nome: String, filtro: FiltroWeb, liste: Map<String, Bloom>): Decisione {
    if (!filtro.attivo) return Decisione.Consenti
    val n = normalizza(nome)
    if (n.isEmpty() || '.' !in n) return Decisione.Consenti
    if (n in filtro.dohSpento) return Decisione.Inesistente
    filtro.ricercaSicura.firstOrNull { n in it.nomi }?.let { return Decisione.Riscrivi(it.verso) }
    val domini = dominiDi(n)
    if (domini.any { it in filtro.consentiti }) return Decisione.Consenti
    if (domini.any { it in filtro.bloccati }) return Decisione.Blocca(GENITORE)
    // Le categorie silenziose per ultime: se un sito è anche in un'altra, il figlio lo sa.
    for (c in filtro.categorie.sortedBy { it in filtro.silenziose } + FiltroWeb.DOH) {
        val b = liste[c] ?: continue
        if (domini.any { b.contiene(it) }) return Decisione.Blocca(c)
    }
    return Decisione.Consenti
}
