// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

import java.time.Instant
import java.time.LocalTime

/** Perché un'app è bloccata in questo momento. */
enum class Motivo {
    PAUSA, NOTTE, BLOCCATA, LIMITE_APP, LIMITE_GIORNALIERO, LIMITE_DISPOSITIVO, NUOVA,

    /** Chiamata non consentita: la decide [Chiamate], non il [Decisore]. */
    CHIAMATA;

    /** È fermo tutto il dispositivo, non una sola app: solo allora c'è il pulsante di emergenza. */
    val tutto get() = this == PAUSA || this == NOTTE || this == LIMITE_GIORNALIERO || this == LIMITE_DISPOSITIVO
}

/**
 * Decide se un'app si può usare adesso (ADR-0024). Funzione pura: nessuna chiamata ad Android.
 *
 * Le app essenziali (telefono, emergenze, interfaccia di sistema, schermata iniziale, questa
 * app) non si bloccano mai: il figlio deve poter chiamare sempre.
 */
object Decisore {
    val ESSENZIALI = setOf(
        "org.eduwisp.family",
        "android",
        "com.android.systemui",
        "com.android.phone",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.server.telecom",
        "com.android.emergency",
        "com.google.android.apps.safetyhub",
        "com.android.settings",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.incallui",
    )

    fun esente(pacchetto: String, regole: Regole, avvio: Set<String> = emptySet()): Boolean =
        pacchetto in ESSENZIALI || pacchetto in avvio || pacchetto in regole.sempreConsentite

    fun inNotte(regole: Regole, ora: LocalTime): Boolean {
        val dalle = regole.notteDalle ?: return false
        val fino = regole.notteFino ?: return false
        return if (dalle <= fino) ora >= dalle && ora < fino else ora >= dalle || ora < fino
    }

    /** Uso di oggi su tutti i dispositivi personali: questo (aggiornato adesso) più gli altri. */
    fun usoComplessivo(uso: Map<String, Long>, regole: Regole): Map<String, Long> =
        (uso.keys + regole.usoAltri.keys).associateWith { (uso[it] ?: 0) + (regole.usoAltri[it] ?: 0) }

    /** Secondi coperti dall'extra di quella app: non consumano il tempo delle altre. */
    private fun coperti(pacchetto: String, secondi: Long, regole: Regole): Long =
        regole.tempoExtraApp[pacchetto].orEmpty().sumOf { (secondi - it.da).coerceIn(0, it.minuti * 60L) }

    /** Secondi usati oggi, su tutti i dispositivi, che contano per il limite giornaliero. */
    fun usoTotale(uso: Map<String, Long>, regole: Regole, avvio: Set<String> = emptySet()): Long =
        usoComplessivo(uso, regole).filterKeys { !esente(it, regole, avvio) }
            .entries.sumOf { (p, s) -> s - coperti(p, s, regole) }

    /** Come [usoTotale], ma solo su questo dispositivo (per il suo limite specifico). */
    fun usoDispositivo(uso: Map<String, Long>, regole: Regole, avvio: Set<String> = emptySet()): Long {
        val tutti = usoComplessivo(uso, regole)
        return uso.filterKeys { !esente(it, regole, avvio) }
            .entries.sumOf { (p, s) -> (s - coperti(p, tutti.getValue(p), regole)).coerceAtLeast(0) }
    }

    private fun restano(limite: Int?, usati: Long, regole: Regole): Long? =
        limite?.let { ((it + regole.tempoExtraOggi) * 60L - usati).coerceAtLeast(0) }

    /** Secondi ancora disponibili oggi qui (il limite più stretto), o null se non c'è un limite. */
    fun rimanenti(uso: Map<String, Long>, regole: Regole, avvio: Set<String> = emptySet()): Long? = listOfNotNull(
        restano(regole.limiteGiornaliero, usoTotale(uso, regole, avvio), regole),
        restano(regole.limiteDispositivo, usoDispositivo(uso, regole, avvio), regole),
    ).minOrNull()

    fun valuta(
        pacchetto: String,
        regole: Regole,
        uso: Map<String, Long>,
        ora: LocalTime,
        adesso: Instant,
        avvio: Set<String> = emptySet(),
        /** Senza icona sono finestre di sistema (condivisione, scelta dei file): mai nel blocco generale. */
        conIcona: Boolean = true,
    ): Motivo? {
        if (esente(pacchetto, regole, avvio)) return null
        regole.pausaFino?.let { if (adesso.isBefore(it)) return Motivo.PAUSA }
        if (inNotte(regole, ora)) return Motivo.NOTTE
        val usata = usoComplessivo(uso, regole)[pacchetto] ?: 0
        val extra = regole.tempoExtraApp[pacchetto].orEmpty()
        // L'extra per questa app vale anche a tempo finito o se è bloccata; notte e pausa restano.
        if (extra.any { usata < it.fine }) return null
        if (pacchetto in regole.appBloccate) return Motivo.BLOCCATA
        if (conIcona && regole.appApprovate != null && pacchetto !in regole.appApprovate) return Motivo.NUOVA
        if (regole.soloScelte && conIcona && pacchetto !in regole.appScelte && pacchetto !in regole.limitiApp) return Motivo.BLOCCATA
        regole.limitiApp[pacchetto]?.let { if (usata >= (it + extra.sumOf(ExtraApp::minuti)) * 60L) return Motivo.LIMITE_APP }
        if (restano(regole.limiteGiornaliero, usoTotale(uso, regole, avvio), regole) == 0L) return Motivo.LIMITE_GIORNALIERO
        if (restano(regole.limiteDispositivo, usoDispositivo(uso, regole, avvio), regole) == 0L) return Motivo.LIMITE_DISPOSITIVO
        return null
    }
}
