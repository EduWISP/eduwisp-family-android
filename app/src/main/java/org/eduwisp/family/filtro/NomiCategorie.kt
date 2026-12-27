// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

import android.content.Context
import org.eduwisp.family.R

/**
 * Nome di una categoria del filtro web nella lingua del telefono. Le chiavi sono fisse
 * (`filtro_web.py`); il nome mandato dal server (in italiano) resta solo per le chiavi nuove.
 */
fun nomeCategoria(ctx: Context, chiave: String, delServer: String?): String = when (chiave) {
    "adulti" -> ctx.getString(R.string.fw_cat_adulti)
    "azzardo" -> ctx.getString(R.string.fw_cat_azzardo)
    "incontri" -> ctx.getString(R.string.fw_cat_incontri)
    "chat" -> ctx.getString(R.string.fw_cat_chat)
    "social" -> ctx.getString(R.string.fw_cat_social)
    "armi" -> ctx.getString(R.string.fw_cat_armi)
    "droghe" -> ctx.getString(R.string.fw_cat_droghe)
    "violenza" -> ctx.getString(R.string.fw_cat_violenza)
    "pubblicita" -> ctx.getString(R.string.fw_cat_pubblicita)
    else -> delServer ?: chiave
}
