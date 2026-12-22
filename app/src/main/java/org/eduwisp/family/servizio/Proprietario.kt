// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.servizio

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.os.UserManager
import android.util.Log
import org.eduwisp.family.Archivio
import org.eduwisp.family.Telefono

/**
 * L'app come **device owner** (ADR-0039), come fa Family Link: si ottiene solo su un telefono
 * appena ripristinato, con il QR o con `adb shell dpm set-device-owner`. Se non lo è, non
 * cambia nulla: restano amministratore del dispositivo e accessibilità.
 *
 * - Figlio minorenne e protetto: niente VPN né DNS privato configurabili (il DNS torna
 *   automatico) e app non disinstallabile.
 * - Permessi: per i minorenni l'app concede da sé posizione e notifiche, senza le finestre di
 *   sistema. Dai 18 anni non concede più nulla da sola: decide il ragazzo (ADR-0024).
 * - Rimozione consentita dal familiare (o 18 anni): tutto torna libero e l'app può lasciare
 *   il ruolo e farsi disinstallare.
 *
 * Mai nascosta: l'app resta visibile con la sua notifica. Le chiamate d'emergenza non si
 * toccano.
 */
object Proprietario {
    private const val TAG = "EduWispFamily"

    /** Restrizioni di Android tenute finché il figlio è protetto. */
    val RESTRIZIONI: List<String> = buildList {
        add(UserManager.DISALLOW_CONFIG_VPN)
        if (Build.VERSION.SDK_INT >= 29) add(UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
    }

    /** Permessi che l'app si concede per un minorenne (posizione sempre, notifiche). */
    val PERMESSI: List<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun attivo(ctx: Context): Boolean =
        ctx.getSystemService(DevicePolicyManager::class.java).isDeviceOwnerApp(ctx.packageName)

    /** Allinea restrizioni e permessi alle regole correnti. Senza il ruolo non fa nulla. */
    fun applica(ctx: Context, archivio: Archivio = Archivio(ctx)) {
        if (!attivo(ctx)) return
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
        val admin = Telefono.amministratore(ctx)
        val regole = archivio.regole
        val protetta = archivio.protetta
        try {
            for (r in RESTRIZIONI) {
                if (protetta) dpm.addUserRestriction(admin, r) else dpm.clearUserRestriction(admin, r)
            }
            // DNS privato su «automatico»: nessun server scelto a mano aggira i filtri.
            if (protetta && Build.VERSION.SDK_INT >= 29) dpm.setGlobalPrivateDnsModeOpportunistic(admin)
            dpm.setUninstallBlocked(admin, ctx.packageName, protetta)
            // Filtro web (ADR-0042): VPN sempre accesa, avviata dal sistema anche dopo il
            // riavvio. Senza «lockdown»: la VPN porta solo il DNS, e con le impostazioni VPN
            // bloccate il figlio non la spegne comunque.
            vpnSempre(dpm, admin, ctx, archivio.collegato && regole.filtroWeb.attivo && protetta)

            val concedi = archivio.collegato && regole.posizione && !regole.maggiorenne
            val stato = if (concedi) DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
            else DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT
            for (p in PERMESSI) dpm.setPermissionGrantState(admin, ctx.packageName, p, stato)
        } catch (e: SecurityException) {
            Log.w(TAG, "device owner: ${e.message}")
        }
    }

    /** Prima della disinstallazione consentita: tutto libero e ruolo lasciato. */
    fun lascia(ctx: Context) {
        if (!attivo(ctx)) return
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
        val admin = Telefono.amministratore(ctx)
        try {
            for (r in RESTRIZIONI) dpm.clearUserRestriction(admin, r)
            dpm.setUninstallBlocked(admin, ctx.packageName, false)
            vpnSempre(dpm, admin, ctx, false)
            for (p in PERMESSI) {
                dpm.setPermissionGrantState(admin, ctx.packageName, p, DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT)
            }
            @Suppress("DEPRECATION")
            dpm.clearDeviceOwnerApp(ctx.packageName)
        } catch (e: SecurityException) {
            Log.w(TAG, "device owner: ${e.message}")
        }
    }

    private fun vpnSempre(dpm: DevicePolicyManager, admin: android.content.ComponentName, ctx: Context, accesa: Boolean) {
        try {
            if (accesa) {
                dpm.setAlwaysOnVpnPackage(admin, ctx.packageName, false)
            } else if (dpm.getAlwaysOnVpnPackage(admin) == ctx.packageName) {
                dpm.setAlwaysOnVpnPackage(admin, null, false)
            }
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            Log.w(TAG, "VPN sempre accesa: ${e.message}")
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "VPN sempre accesa: ${e.message}") // dispositivo senza VPN
        }
    }
}
