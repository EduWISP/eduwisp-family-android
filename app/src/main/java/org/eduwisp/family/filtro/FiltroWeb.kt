// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

import org.json.JSONArray
import org.json.JSONObject

/** Una lista del server: filtro di Bloom di [bit] bit e [funzioni] funzioni. */
data class InfoLista(val versione: String, val bit: Long, val funzioni: Int)

/** Nomi da sostituire con [verso] per la ricerca sicura (Google, YouTube, Bing, DuckDuckGo). */
data class RicercaSicura(val nomi: Set<String>, val verso: String)

/**
 * Filtro web ricevuto con le regole (`filtro_web`, ADR-0042). Il telefono risolve i nomi da
 * solo: al server tornano soltanto i tentativi bloccati.
 */
data class FiltroWeb(
    val attivo: Boolean = false,
    val categorie: List<String> = emptyList(),
    val nomiCategorie: Map<String, String> = emptyMap(),
    val consentiti: Set<String> = emptySet(),
    val bloccati: Set<String> = emptySet(),
    val liste: Map<String, InfoLista> = emptyMap(),
    val ricercaSicura: List<RicercaSicura> = emptyList(),
    val dohSpento: Set<String> = emptySet(),
    /** Categorie senza notifica al figlio e senza tentativi al server (la pubblicità). */
    val silenziose: Set<String> = emptySet(),
) {
    fun json(): JSONObject = JSONObject()
        .put("attivo", attivo)
        .put("categorie", JSONArray(categorie))
        .put("nomi_categorie", JSONObject(nomiCategorie))
        .put("consentiti", JSONArray(consentiti.sorted()))
        .put("bloccati", JSONArray(bloccati.sorted()))
        .put(
            "liste",
            JSONObject().apply {
                liste.forEach { (c, l) -> put(c, JSONObject().put("versione", l.versione).put("bit", l.bit).put("funzioni", l.funzioni)) }
            },
        )
        .put("ricerca_sicura", JSONArray(ricercaSicura.map { JSONObject().put("nomi", JSONArray(it.nomi.sorted())).put("verso", it.verso) }))
        .put("doh_spento", JSONArray(dohSpento.sorted()))
        .put("silenziose", JSONArray(silenziose.sorted()))

    companion object {
        /** Categoria dei servizi di DNS cifrato: bloccati sempre, senza avvisi. */
        const val DOH = "doh"

        fun da(j: JSONObject?): FiltroWeb {
            if (j == null) return FiltroWeb()
            return FiltroWeb(
                attivo = j.optBoolean("attivo"),
                // Anche se il server ne manda una che questa versione non applica, si ignora.
                categorie = j.optJSONArray("categorie").stringhe().filter { Funzioni.supporta(it) },
                nomiCategorie = j.optJSONObject("nomi_categorie")?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } }.orEmpty(),
                consentiti = j.optJSONArray("consentiti").stringhe().toSet(),
                bloccati = j.optJSONArray("bloccati").stringhe().toSet(),
                liste = j.optJSONObject("liste")?.let { o ->
                    o.keys().asSequence().filter { Funzioni.supporta(it) }.associateWith { k ->
                        o.getJSONObject(k).let { InfoLista(it.getString("versione"), it.getLong("bit"), it.getInt("funzioni")) }
                    }
                }.orEmpty(),
                ricercaSicura = j.optJSONArray("ricerca_sicura")?.let { a ->
                    (0 until a.length()).map { i -> a.getJSONObject(i).let { RicercaSicura(it.getJSONArray("nomi").stringhe().toSet(), it.getString("verso")) } }
                }.orEmpty(),
                dohSpento = j.optJSONArray("doh_spento").stringhe().toSet(),
                silenziose = j.optJSONArray("silenziose").stringhe().toSet(),
            )
        }

        private fun JSONArray?.stringhe(): List<String> =
            if (this == null) emptyList() else (0 until length()).map { getString(it) }
    }
}
