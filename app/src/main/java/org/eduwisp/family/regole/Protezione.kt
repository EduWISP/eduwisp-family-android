// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

/**
 * Riconosce le schermate da cui si potrebbe togliere l'app (ADR-0024): disinstallazione,
 * disattivazione dell'amministratore o dell'accessibilità, arresto forzato, cancellazione dei
 * dati. Le copre la richiesta del PIN del familiare. È un'euristica sui testi visibili: un
 * telefono con un'interfaccia molto diversa può sfuggire, e allora resta l'avviso al familiare
 * quando una protezione si spegne o il telefono smette di comunicare.
 */
object Protezione {
    val IMPOSTAZIONI = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.miui.securitycenter",
        "com.coloros.safecenter",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
    )

    private val PERICOLOSE = listOf(
        // italiano
        "disinstall", "disattiv", "arresto forzato", "forza arresto", "cancella dati",
        "cancella spazio", "cancella memoria", "rimuovi", "usa ", "consenti", "notific",
        // inglese
        "uninstall", "deactivat", "force stop", "clear storage", "clear data", "remove", "use ",
        "turn off", "allow", "permit", "notification",
    )

    /** Nomi dell'app in tutte le lingue: Android può mostrarla nella lingua del sistema. */
    val NOMI = setOf("EduWISP Controllo familiare", "EduWISP Family Control")

    fun daProteggere(pacchetto: String, testi: List<String>, nomiApp: Collection<String> = NOMI): Boolean {
        if (pacchetto !in IMPOSTAZIONI) return false
        val minuscoli = testi.map { it.lowercase() }
        val nomi = nomiApp.map { it.lowercase() }
        if (minuscoli.none { t -> nomi.any { it in t } }) return false
        return minuscoli.any { t -> PERICOLOSE.any { it in t } }
    }
}
