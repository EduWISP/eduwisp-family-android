// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.servizio

import android.net.Uri
import android.os.Build
import android.telecom.CallRedirectionService
import android.telecom.PhoneAccountHandle
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import org.eduwisp.family.Archivio
import org.eduwisp.family.regole.Chiamate
import org.eduwisp.family.regole.Motivo
import org.eduwisp.family.ui.BloccoActivity

/**
 * Android chiede qui il permesso prima di ogni chiamata in uscita (ADR-0029). Non si registra e
 * non si invia niente: né il numero né il fatto che si sia chiamato. Qualsiasi errore lascia
 * partire la chiamata.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class FiltroChiamate : CallRedirectionService() {
    override fun onPlaceCall(handle: Uri, initialPhoneAccount: PhoneAccountHandle, allowInteractiveResponse: Boolean) {
        val parte = try {
            handle.scheme != "tel" || handle.schemeSpecificPart.orEmpty().let {
                Chiamate.puoPartire(it, Archivio(this).regole, emergenza(it))
            }
        } catch (e: RuntimeException) {
            Log.w("EduWispFamily", "filtro chiamate: ${e.javaClass.simpleName}")
            true
        }
        if (parte) {
            placeCallUnmodified()
            return
        }
        cancelCall()
        try {
            startActivity(BloccoActivity.blocco(this, Motivo.CHIAMATA, "", ""))
        } catch (e: RuntimeException) {
            Log.w("EduWispFamily", "avviso chiamata: ${e.javaClass.simpleName}")
        }
    }

    /** I numeri di emergenza del Paese e della SIM; se il telefono non sa rispondere, resta l'elenco fisso. */
    private fun emergenza(numero: String): Boolean = try {
        getSystemService(TelephonyManager::class.java).isEmergencyNumber(numero)
    } catch (e: RuntimeException) {
        false
    }
}
