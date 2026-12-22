// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.channels.FileChannel

/**
 * Liste del filtro web sul telefono: si scaricano dal server della famiglia solo quando cambia
 * la versione (ETag), in `files/filtro-web/<categoria>.bloom`, e si leggono mappate in memoria.
 * Nessun servizio esterno.
 */
object Liste {
    private const val TAG = "EduWispFamily"

    private fun cartella(ctx: Context) = File(ctx.filesDir, "filtro-web").apply { mkdirs() }

    private fun versioneSalvata(ctx: Context, c: String) = File(cartella(ctx), "$c.versione").takeIf { it.isFile }?.readText()

    /** Scarica le liste cambiate e cancella quelle non più usate. Vero se qualcosa è cambiato. */
    fun aggiorna(ctx: Context, server: String, token: String?, filtro: FiltroWeb): Boolean {
        var cambiate = false
        val dir = cartella(ctx)
        for ((c, info) in filtro.liste) {
            if (versioneSalvata(ctx, c) == info.versione && File(dir, "$c.bloom").isFile) continue
            try {
                val url = URL(server.trimEnd('/') + "/api/family/v1/telefono/filtro-web/liste/" + c)
                val conn = url.openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 20_000
                    conn.readTimeout = 60_000
                    conn.instanceFollowRedirects = false
                    token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
                    if (conn.responseCode != 200) {
                        Log.w(TAG, "lista $c: HTTP ${conn.responseCode}")
                        continue
                    }
                    val tmp = File(dir, "$c.bloom.tmp")
                    conn.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                    if (tmp.length() * 8 != info.bit) {
                        tmp.delete()
                        Log.w(TAG, "lista $c: dimensione inattesa")
                        continue
                    }
                    tmp.renameTo(File(dir, "$c.bloom"))
                    File(dir, "$c.versione").writeText(info.versione)
                    cambiate = true
                } finally {
                    conn.disconnect()
                }
            } catch (e: IOException) {
                Log.i(TAG, "lista $c: ${e.message}")
            }
        }
        val usate = filtro.liste.keys
        dir.listFiles()?.forEach { f ->
            if (f.name.substringBefore('.') !in usate) {
                f.delete()
                cambiate = true
            }
        }
        return cambiate
    }

    /** Filtri pronti per le categorie del server; quelle non ancora scaricate mancano. */
    fun carica(ctx: Context, filtro: FiltroWeb): Map<String, Bloom> {
        val dir = cartella(ctx)
        return filtro.liste.mapNotNull { (c, info) ->
            val f = File(dir, "$c.bloom")
            if (!f.isFile || versioneSalvata(ctx, c) != info.versione) return@mapNotNull null
            try {
                RandomAccessFile(f, "r").use { r ->
                    c to Bloom(r.channel.map(FileChannel.MapMode.READ_ONLY, 0, r.length()), info.bit, info.funzioni)
                }
            } catch (e: IOException) {
                null
            }
        }.toMap()
    }
}
