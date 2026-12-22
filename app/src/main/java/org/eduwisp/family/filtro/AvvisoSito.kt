// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import org.eduwisp.family.Archivio
import org.eduwisp.family.R
import org.eduwisp.family.api.Esito

/**
 * Il filtro non è mai nascosto (ADR-0042): quando un sito è bloccato il figlio lo sa, e dalla
 * notifica può chiedere al genitore di aprirlo.
 */
class AvvisoSito : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val sito = intent.getStringExtra(SITO) ?: return
        val fine = goAsync()
        Thread {
            val r = Archivio(ctx).api().chiediSito(sito)
            val testo = ctx.getString(if (r is Esito.Ok) R.string.richiesta_sito_inviata else R.string.richiesta_sito_errore, sito)
            notifica(ctx, sito.hashCode(), ctx.getString(R.string.sito_bloccato_titolo), testo, null)
            fine.finish()
        }.start()
    }

    companion object {
        private const val TAG = "EduWispFamily"
        private const val CANALE = "filtro_web"
        private const val SITO = "sito"

        fun mostra(ctx: Context, sito: String, categoria: String) {
            val chiedi = PendingIntent.getBroadcast(
                ctx,
                sito.hashCode(),
                Intent(ctx, AvvisoSito::class.java).putExtra(SITO, sito),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            notifica(ctx, sito.hashCode(), ctx.getString(R.string.sito_bloccato_titolo), ctx.getString(R.string.sito_bloccato_testo, sito, categoria), chiedi)
        }

        private fun notifica(ctx: Context, id: Int, titolo: String, testo: String, chiedi: PendingIntent?) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                val c = NotificationChannel(CANALE, ctx.getString(R.string.canale_filtro), NotificationManager.IMPORTANCE_DEFAULT)
                c.description = ctx.getString(R.string.canale_filtro_descrizione)
                nm.createNotificationChannel(c)
            }
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CANALE) else Notification.Builder(ctx)
            b.setSmallIcon(R.drawable.ic_notifica)
                .setContentTitle(titolo)
                .setContentText(testo)
                .setStyle(Notification.BigTextStyle().bigText(testo))
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
            if (chiedi != null) {
                @Suppress("DEPRECATION")
                b.addAction(Notification.Action.Builder(null, ctx.getString(R.string.chiedi_di_aprirlo), chiedi).build())
            }
            try {
                nm.notify(1000 + (id and 0xffff), b.build())
            } catch (e: SecurityException) {
                Log.w(TAG, "notifica del filtro: ${e.message}")
            }
        }
    }
}
