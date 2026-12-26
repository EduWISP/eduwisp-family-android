// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

import org.eduwisp.family.BuildConfig

/**
 * Funzioni che questa versione dell'app sa applicare, dichiarate al server con lo stato: il
 * server manda solo le categorie che il telefono supporta e il genitore vede quali mancano.
 * La versione per i negozi di app non blocca la pubblicità (ADR-0042).
 */
object Funzioni {
    const val PUBBLICITA = "pubblicita"

    val elenco: List<String> = buildList {
        if (BuildConfig.BLOCCO_PUBBLICITA) add(PUBBLICITA)
    }

    /** Categoria che questa versione dell'app può applicare. */
    fun supporta(categoria: String): Boolean = categoria != PUBBLICITA || PUBBLICITA in elenco
}
