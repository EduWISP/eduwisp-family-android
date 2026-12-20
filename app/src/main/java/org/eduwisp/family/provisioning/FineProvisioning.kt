// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.provisioning

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import org.eduwisp.family.Archivio
import org.eduwisp.family.BuildConfig
import org.eduwisp.family.regole.CollegaQr
import org.eduwisp.family.servizio.Proprietario

/**
 * Ultimo passo del provisioning con il QR (ADR-0039). Il QR preparato dall'app del genitore
 * può portare anche il collegamento (`eduwisp_collega`, lo stesso testo del QR di sempre):
 * lo si tiene da parte e la schermata dell'app collega il telefono alla prima apertura.
 */
class FineProvisioning : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extra = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, PersistableBundle::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
        }
        val archivio = Archivio(this)
        val testo = extra?.getString(CHIAVE)
        if (CollegaQr.leggi(testo, BuildConfig.DEBUG) != null) archivio.collegaInAttesa = testo
        Proprietario.applica(this, archivio)
        // Il provisioning termina comunque: se il collegamento manca, si fa con il QR di sempre.
        setResult(RESULT_OK)
        finish()
    }

    companion object {
        const val CHIAVE = "eduwisp_collega"
    }
}
