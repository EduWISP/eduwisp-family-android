// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

import java.time.Instant
import java.time.LocalTime

/** Perché un'app è bloccata in questo momento. */
enum class Motivo { PAUSA, NOTTE, BLOCCATA, LIMITE_APP, LIMITE_GIORNALIERO }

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

    /** Secondi usati oggi da tutte le app che contano per il limite giornaliero. */
    fun usoTotale(uso: Map<String, Long>, regole: Regole, avvio: Set<String> = emptySet()): Long =
        uso.filterKeys { !esente(it, regole, avvio) }.values.sum()

    /** Secondi ancora disponibili oggi, o null se non c'è un limite giornaliero. */
    fun rimanenti(uso: Map<String, Long>, regole: Regole, avvio: Set<String> = emptySet()): Long? {
        val limite = regole.limiteGiornaliero ?: return null
        return ((limite + regole.tempoExtraOggi) * 60L - usoTotale(uso, regole, avvio)).coerceAtLeast(0)
    }

    fun valuta(
        pacchetto: String,
        regole: Regole,
        uso: Map<String, Long>,
        ora: LocalTime,
        adesso: Instant,
        avvio: Set<String> = emptySet(),
    ): Motivo? {
        if (esente(pacchetto, regole, avvio)) return null
        regole.pausaFino?.let { if (adesso.isBefore(it)) return Motivo.PAUSA }
        if (inNotte(regole, ora)) return Motivo.NOTTE
        if (pacchetto in regole.appBloccate) return Motivo.BLOCCATA
        regole.limitiApp[pacchetto]?.let { if ((uso[pacchetto] ?: 0) >= it * 60L) return Motivo.LIMITE_APP }
        if (rimanenti(uso, regole, avvio) == 0L) return Motivo.LIMITE_GIORNALIERO
        return null
    }
}
