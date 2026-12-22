// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

import org.eduwisp.family.filtro.FiltroWeb
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/** Tempo extra di oggi per una sola app: [minuti] a partire da [da] secondi di uso. */
data class ExtraApp(val da: Long, val minuti: Int) {
    val fine: Long get() = da + minuti * 60L
}

/** Regole ricevute da `GET /api/family/v1/telefono/regole` (ADR-0024). */
data class Regole(
    val versione: Int = 0,
    val figlio: String = "",
    val familiari: List<String> = emptyList(),
    /** Minuti al giorno per tutte le app insieme; null = nessun limite. */
    val limiteGiornaliero: Int? = null,
    val tempoExtraOggi: Int = 0,
    /** Giorno a cui si riferiscono extra e uso degli altri dispositivi; null = server vecchio. */
    val giorno: LocalDate? = null,
    val tempoExtraApp: Map<String, List<ExtraApp>> = emptyMap(),
    /** Minuti al giorno solo su questo dispositivo, oltre al limite complessivo. */
    val limiteDispositivo: Int? = null,
    /** Secondi usati oggi sugli altri dispositivi personali del figlio. */
    val usoAltri: Map<String, Long> = emptyMap(),
    val notteDalle: LocalTime? = null,
    val notteFino: LocalTime? = null,
    val appBloccate: Set<String> = emptySet(),
    /** Tutto bloccato, anche le app nuove, tranne [appScelte] e quelle con un tempo. */
    val soloScelte: Boolean = false,
    val appScelte: Set<String> = emptySet(),
    /** App che c'erano già o approvate dal genitore; null = le app nuove non si bloccano. */
    val appApprovate: Set<String>? = null,
    val limitiApp: Map<String, Int> = emptyMap(),
    val sempreConsentite: Set<String> = emptySet(),
    val pausaFino: Instant? = null,
    /** Se il telefono deve inviare la posizione (sempre sotto i 18 anni, poi solo con consenso). */
    val posizione: Boolean = true,
    val maggiorenne: Boolean = false,
    val consensoPosizione: Boolean? = null,
    /** Il familiare ha confermato la disinstallazione, oppure il figlio ha 18 anni. */
    val rimozioneConsentita: Boolean = false,
    /** Impronta del PIN scelto dal genitore nella sua app; si salva a parte, non con le regole. */
    val pin: String? = null,
    /** Secondi di posizione in tempo reale chiesti da un familiare; non si salvano. */
    val dalVivo: Int = 0,
    /** Versione che il genitore ha autorizzato a installare (ADR-0034); vuota = niente. */
    val aggiornamentoAutorizzato: String = "",
    /** Nomi dei luoghi salvati dai familiari, per trasparenza. */
    val luoghi: List<String> = emptyList(),
    /** Chiamate in uscita solo verso emergenze e [numeriConsentiti]. */
    val bloccaChiamate: Boolean = false,
    val numeriConsentiti: List<Contatto> = emptyList(),
    /** Filtro web per età (ADR-0042). */
    val filtroWeb: FiltroWeb = FiltroWeb(),
) {
    /** Le protezioni contro la disinstallazione valgono solo per i minorenni non «liberati». */
    val protetta: Boolean get() = !maggiorenne && !rimozioneConsentita

    /** Le regole senza extra e uso di un giorno passato (telefono rimasto senza rete). */
    fun per(oggi: LocalDate): Regole =
        if (giorno == null || giorno == oggi) this else copy(tempoExtraOggi = 0, tempoExtraApp = emptyMap(), usoAltri = emptyMap())

    fun json(): JSONObject = JSONObject()
        .put("versione", versione)
        .put("figlio", figlio)
        .put("familiari", JSONArray(familiari))
        .put("limite_giornaliero", limiteGiornaliero ?: JSONObject.NULL)
        .put("tempo_extra_oggi", tempoExtraOggi)
        .put("giorno", giorno?.toString() ?: JSONObject.NULL)
        .put(
            "tempo_extra_app",
            JSONObject(tempoExtraApp.mapValues { (_, l) -> JSONArray(l.map { JSONObject().put("da", it.da).put("minuti", it.minuti) }) }),
        )
        .put("limite_dispositivo", limiteDispositivo ?: JSONObject.NULL)
        .put("uso_altri", JSONObject(usoAltri))
        .put("notte_dalle", notteDalle?.let(::ora) ?: JSONObject.NULL)
        .put("notte_fino", notteFino?.let(::ora) ?: JSONObject.NULL)
        .put("app_bloccate", JSONArray(appBloccate.sorted()))
        .put("solo_scelte", soloScelte)
        .put("app_scelte", JSONArray(appScelte.sorted()))
        .put("app_approvate", appApprovate?.let { JSONArray(it.sorted()) } ?: JSONObject.NULL)
        .put("limiti_app", JSONObject(limitiApp))
        .put("sempre_consentite", JSONArray(sempreConsentite.sorted()))
        .put("pausa_fino", pausaFino?.toString() ?: JSONObject.NULL)
        .put("posizione", posizione)
        .put("luoghi", JSONArray(luoghi))
        .put("blocca_chiamate", bloccaChiamate)
        .put("numeri_consentiti", JSONArray(numeriConsentiti.map { JSONObject().put("nome", it.nome).put("numero", it.numero) }))
        .put("maggiorenne", maggiorenne)
        .put("consenso_posizione", consensoPosizione ?: JSONObject.NULL)
        .put("rimozione_consentita", rimozioneConsentita)
        .put("filtro_web", filtroWeb.json())

    companion object {
        private fun ora(t: LocalTime) = "%02d:%02d".format(t.hour, t.minute)

        fun da(j: JSONObject): Regole = Regole(
            versione = j.optInt("versione"),
            figlio = j.optString("figlio"),
            familiari = j.optJSONArray("familiari").stringhe(),
            limiteGiornaliero = j.intero("limite_giornaliero"),
            tempoExtraOggi = j.optInt("tempo_extra_oggi"),
            giorno = j.testo("giorno")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            tempoExtraApp = j.optJSONObject("tempo_extra_app")?.let { o ->
                o.keys().asSequence().associateWith { k ->
                    o.getJSONArray(k).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { ExtraApp(it.getLong("da"), it.getInt("minuti")) } } }
                }
            }.orEmpty(),
            limiteDispositivo = j.intero("limite_dispositivo"),
            usoAltri = j.optJSONObject("uso_altri")?.let { o -> o.keys().asSequence().associateWith { o.getLong(it) } }.orEmpty(),
            notteDalle = j.orario("notte_dalle"),
            notteFino = j.orario("notte_fino"),
            appBloccate = j.optJSONArray("app_bloccate").stringhe().toSet(),
            soloScelte = j.optBoolean("solo_scelte"),
            appScelte = j.optJSONArray("app_scelte").stringhe().toSet(),
            appApprovate = j.optJSONArray("app_approvate")?.stringhe()?.toSet(),
            limitiApp = j.optJSONObject("limiti_app")?.let { o ->
                o.keys().asSequence().mapNotNull { k -> o.optInt(k, -1).takeIf { it >= 0 }?.let { k to it } }.toMap()
            }.orEmpty(),
            sempreConsentite = j.optJSONArray("sempre_consentite").stringhe().toSet(),
            pausaFino = j.istante("pausa_fino"),
            posizione = j.optBoolean("posizione", true),
            maggiorenne = j.optBoolean("maggiorenne"),
            consensoPosizione = if (j.isNull("consenso_posizione")) null else j.optBoolean("consenso_posizione"),
            rimozioneConsentita = j.optBoolean("rimozione_consentita"),
            pin = j.testo("pin"),
            dalVivo = j.optInt("dal_vivo"),
            aggiornamentoAutorizzato = j.optString("aggiornamento_autorizzato"),
            luoghi = j.optJSONArray("luoghi").stringhe(),
            bloccaChiamate = j.optBoolean("blocca_chiamate"),
            numeriConsentiti = j.optJSONArray("numeri_consentiti")?.let { a ->
                (0 until a.length()).map { i -> a.getJSONObject(i).let { Contatto(it.getString("nome"), it.getString("numero")) } }
            }.orEmpty(),
            filtroWeb = FiltroWeb.da(j.optJSONObject("filtro_web")),
        )

        private fun JSONArray?.stringhe(): List<String> =
            if (this == null) emptyList() else (0 until length()).map { getString(it) }

        private fun JSONObject.testo(nome: String): String? =
            if (!has(nome) || isNull(nome)) null else optString(nome).takeIf { it.isNotBlank() }

        private fun JSONObject.intero(nome: String): Int? =
            if (!has(nome) || isNull(nome)) null else optInt(nome)

        private fun JSONObject.orario(nome: String): LocalTime? = testo(nome)?.let {
            try {
                LocalTime.parse(it)
            } catch (e: DateTimeParseException) {
                null
            }
        }

        private fun JSONObject.istante(nome: String): Instant? = testo(nome)?.let {
            try {
                OffsetDateTime.parse(it).toInstant()
            } catch (e: DateTimeParseException) {
                try {
                    Instant.parse(it)
                } catch (e2: DateTimeParseException) {
                    null
                }
            }
        }
    }
}
