// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.api

import org.eduwisp.family.regole.Regole
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Esito di una chiamata all'API. */
sealed interface Esito<out T> {
    data class Ok<T>(val valore: T) : Esito<T>
    data class Errore(val codice: Int, val messaggio: String) : Esito<Nothing>
    data class Rete(val motivo: String) : Esito<Nothing>
}

/** Scambio HTTP: in produzione HttpURLConnection, nei test un finto. */
fun interface Trasporto {
    @Throws(IOException::class)
    fun scambia(metodo: String, url: String, token: String?, corpo: String?): Pair<Int, String>
}

class HttpTrasporto(private val timeoutMs: Int = 20_000) : Trasporto {
    override fun scambia(metodo: String, url: String, token: String?, corpo: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = metodo
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = false
            c.setRequestProperty("Accept", "application/json")
            token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            if (corpo != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(corpo.toByteArray(Charsets.UTF_8)) }
            }
            val codice = c.responseCode
            val testo = (if (codice >= 400) c.errorStream else c.inputStream)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: ""
            return codice to testo
        } finally {
            c.disconnect()
        }
    }
}

data class Collegamento(val telefono: String, val token: String, val figlio: String)

data class Posizione(val lat: Double, val lon: Double, val precisioneM: Int?)

data class UsoApp(val pacchetto: String, val nome: String, val secondi: Long)

/** Client dell'API `/api/family/v1/telefono/…` (eduwisp-family, ADR-0024). */
class FamilyApi(
    server: String,
    private val token: () -> String?,
    private val trasporto: Trasporto = HttpTrasporto(),
) {
    private val base = server.trimEnd('/') + "/api/family/v1/telefono/"

    private fun <T> chiama(metodo: String, percorso: String, corpo: JSONObject?, leggi: (String) -> T): Esito<T> {
        val (codice, testo) = try {
            trasporto.scambia(metodo, base + percorso, token(), corpo?.toString())
        } catch (e: IOException) {
            return Esito.Rete(e.message ?: e.javaClass.simpleName)
        }
        return try {
            if (codice in 200..299) {
                Esito.Ok(leggi(testo))
            } else {
                val messaggio = testo.takeIf { it.isNotBlank() }?.let {
                    JSONObject(it).let { j -> j.optString("errore").ifBlank { j.optString("detail") } }
                }.orEmpty()
                Esito.Errore(codice, messaggio.ifBlank { "Errore $codice" })
            }
        } catch (e: JSONException) {
            Esito.Rete("risposta non valida (HTTP $codice)")
        }
    }

    fun collega(codice: String, modello: String, versione: String, tablet: Boolean = false): Esito<Collegamento> = chiama(
        "POST",
        "collega",
        JSONObject().put("codice", codice).put("modello", modello).put("versione", versione)
            .put("tipo", if (tablet) "tablet" else "phone"),
    ) { JSONObject(it).let { j -> Collegamento(j.getString("telefono"), j.getString("token"), j.getString("figlio")) } }

    /** Versione delle regole e secondi di posizione in tempo reale: leggera, si chiede spesso. */
    fun novita(): Esito<Pair<Int, Int>> =
        chiama("GET", "novita", null) { JSONObject(it).let { j -> j.getInt("versione") to j.optInt("dal_vivo") } }

    fun regole(): Esito<Regole> = chiama("GET", "regole", null) { Regole.da(JSONObject(it)) }

    fun stato(
        posizione: Posizione?,
        uso: List<UsoApp>,
        protezioni: Map<String, Boolean>,
        versione: String,
        app: List<Pair<String, String>>? = null,
        chiamate: String = "",
        aggiornamento: Pair<String, Boolean>? = null,
    ): Esito<Regole> {
        val corpo = JSONObject()
            .put("versione", versione)
            .put("protezioni", JSONObject(protezioni))
            .put("chiamate", chiamate)
            // Funzioni di questa versione dell'app (ADR-0042): la versione per i negozi non
            // blocca la pubblicità e il server non gliela manda.
            .put("funzioni", JSONArray(org.eduwisp.family.filtro.Funzioni.elenco))
            .put(
                "uso",
                JSONArray(uso.map { JSONObject().put("pacchetto", it.pacchetto).put("nome", it.nome).put("secondi", it.secondi) }),
            )
        // Solo quando cambia: il server tiene l'ultimo elenco.
        app?.let { l -> corpo.put("app", JSONArray(l.map { JSONObject().put("pacchetto", it.first).put("nome", it.second) })) }
        // Aggiornamento scaricato e verificato dall'app (ADR-0034): il server avvisa il genitore.
        aggiornamento?.let { corpo.put("aggiornamento", JSONObject().put("disponibile", it.first).put("sicurezza", it.second)) }
        posizione?.let {
            corpo.put(
                "posizione",
                JSONObject().put("lat", it.lat).put("lon", it.lon).put("precisione", it.precisioneM ?: JSONObject.NULL),
            )
        }
        return chiama("POST", "stato", corpo) { Regole.da(JSONObject(it)) }
    }

    /** Con [pacchetto] la richiesta vale solo per quell'app. */
    fun tempoExtra(minuti: Int, nota: String, pacchetto: String = "", nome: String = ""): Esito<Unit> = chiama(
        "POST",
        "tempo-extra",
        JSONObject().put("minuti", minuti).put("nota", nota).put("pacchetto", pacchetto).put("nome", nome),
    ) { }

    fun chiediRimozione(): Esito<Regole> = chiama("POST", "rimozione", JSONObject()) { Regole.da(JSONObject(it)) }

    /** Sito bloccato dal filtro web (ADR-0042): solo il nome e la categoria, mai la pagina. */
    fun sitoBloccato(sito: String, categoria: String): Esito<Unit> =
        chiama("POST", "filtro-web/bloccato", JSONObject().put("sito", sito).put("categoria", categoria)) { }

    fun chiediSito(sito: String, nota: String = ""): Esito<Unit> =
        chiama("POST", "filtro-web/richiesta", JSONObject().put("sito", sito).put("nota", nota)) { }

    /** Solo dai 18 anni: il ragazzo tiene o spegne il filtro. */
    fun filtroDaAdulto(resta: Boolean): Esito<Regole> =
        chiama("POST", "filtro-web/da-adulto", JSONObject().put("resta", resta)) { Regole.da(JSONObject(it)) }

    /** ADR-0043: richiesta di aiuto, solo per i familiari. */
    fun chiediAiuto(tipo: String, testo: String, luogo: String, daQuando: String, posizione: android.location.Location?): Esito<Unit> =
        chiama(
            "POST",
            "aiuto",
            JSONObject().put("tipo", tipo).put("testo", testo.trim()).put("luogo", luogo).put("da_quando", daQuando.trim()).apply {
                posizione?.let {
                    put("posizione", JSONObject().put("lat", it.latitude).put("lon", it.longitude).put("accuracy", it.accuracy.toDouble()))
                }
            },
        ) { }

    fun consensoPosizione(consenso: Boolean): Esito<Regole> =
        chiama("POST", "consenso-posizione", JSONObject().put("consenso", consenso)) { Regole.da(JSONObject(it)) }
}
