// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.regole

import java.net.URLDecoder

/** QR mostrato dall'app del genitore: `eduwisp:collega?server=<url>&codice=<10 caratteri>`. */
object CollegaQr {
    private const val INIZIO = "eduwisp:collega?"

    /** Server e codice, o null se il QR è un altro o il server non è sicuro. */
    fun leggi(testo: String?, debug: Boolean = false): Pair<String, String>? {
        if (testo == null || !testo.startsWith(INIZIO)) return null
        val campi = try {
            testo.removePrefix(INIZIO).split("&").associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("=", ""), "UTF-8") }
        } catch (e: IllegalArgumentException) {
            return null
        }
        val server = campi["server"] ?: return null
        val codice = campi["codice"] ?: return null
        if (!serverSicuro(server, debug) || !Regex("[A-Z0-9]{10}").matches(codice)) return null
        return server to codice
    }

    /** Solo HTTPS; in chiaro soltanto il server locale delle build di prova. */
    fun serverSicuro(server: String, debug: Boolean): Boolean = server.startsWith("https://") ||
        (debug && (server.startsWith("http://10.0.2.2:") || server.startsWith("http://127.0.0.1:")))
}
