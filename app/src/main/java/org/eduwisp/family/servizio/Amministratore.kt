// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.servizio

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import org.eduwisp.family.Archivio
import org.eduwisp.family.R

/**
 * Amministratore del dispositivo senza policy (ADR-0024): finché è attivo Android non lascia
 * disinstallare l'app. Disattivarlo chiede il PIN del familiare (lo copre il [Guardiano]).
 */
class Amministratore : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence? =
        if (Archivio(context).protetta) context.getString(R.string.admin_disattivazione) else null

    override fun onDisabled(context: Context, intent: Intent) {
        // Il server avvisa il familiare se la protezione si è spenta senza il suo consenso.
        ServizioControllo.avvia(context, subito = true)
    }
}
