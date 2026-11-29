// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.servizio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Riavvia il controllo dopo l'accensione o un aggiornamento dell'app. */
class Avvio : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ServizioControllo.avvia(context, subito = true)
        }
    }
}
