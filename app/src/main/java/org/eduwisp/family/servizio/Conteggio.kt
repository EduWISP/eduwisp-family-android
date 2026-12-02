// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.servizio

import android.content.Context
import android.os.SystemClock
import org.eduwisp.family.regole.Contatore
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

/**
 * Minuti di oggi per app, contati dal servizio di accessibilità: non serve il permesso «dati di
 * utilizzo». Sul telefono resta solo il giorno in corso.
 */
object Conteggio {
    private var contatore: Contatore? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("uso", Context.MODE_PRIVATE)

    private fun carica(ctx: Context): Contatore = contatore ?: run {
        val oggi = LocalDate.now()
        val p = prefs(ctx)
        val salvati = if (p.getString("giorno", null) == oggi.toString()) {
            try {
                JSONObject(p.getString("app", "{}")!!).let { j -> j.keys().asSequence().associateWith { j.getLong(it) } }
            } catch (e: JSONException) {
                emptyMap()
            }
        } else {
            emptyMap()
        }
        Contatore(oggi, salvati).also { contatore = it }
    }

    @Synchronized
    fun passaA(ctx: Context, pacchetto: String?) {
        val c = carica(ctx)
        c.passaA(pacchetto, SystemClock.elapsedRealtime(), LocalDate.now(), LocalTime.now().toNanoOfDay() / 1_000_000)
        prefs(ctx).edit().putString("giorno", c.giorno.toString()).putString("app", JSONObject(c.millisecondi()).toString()).apply()
    }

    /** Secondi di oggi per app, compreso il tempo dell'app aperta adesso. */
    @Synchronized
    fun oggi(ctx: Context): Map<String, Long> {
        val c = carica(ctx)
        passaA(ctx, c.inCorso)
        return c.secondi()
    }
}
