// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import org.eduwisp.family.regole.Decisore
import org.eduwisp.family.regole.Evento
import org.eduwisp.family.regole.Uso
import org.eduwisp.family.servizio.Amministratore
import org.eduwisp.family.servizio.Guardiano
import java.time.LocalDate
import java.time.ZoneId

/** Lettura dello stato del telefono: protezioni attive, uso di oggi, nomi delle app. */
object Telefono {
    /** Chiavi come in eduwisp-family (`PROTEZIONI`). */
    const val ADMIN = "admin"
    const val ACCESSIBILITA = "accessibility"
    const val POSIZIONE = "location"
    const val USO = "usage_access"
    const val NOTIFICHE = "notification"

    fun amministratore(ctx: Context) = ComponentName(ctx, Amministratore::class.java)

    fun adminAttivo(ctx: Context) =
        ctx.getSystemService(DevicePolicyManager::class.java).isAdminActive(amministratore(ctx))

    fun accessibilitaAttiva(ctx: Context): Boolean {
        val attivi = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        val nostro = ComponentName(ctx, Guardiano::class.java)
        return attivi.split(':').any { ComponentName.unflattenFromString(it) == nostro }
    }

    fun permesso(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun posizionePermessa(ctx: Context) = permesso(ctx, Manifest.permission.ACCESS_FINE_LOCATION)

    /** Prima di Android 10 il permesso di posizione vale già anche in sottofondo. */
    fun posizioneSempre(ctx: Context) =
        if (Build.VERSION.SDK_INT >= 29) permesso(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION) else posizionePermessa(ctx)

    fun posizioneAccesa(ctx: Context): Boolean {
        val lm = ctx.getSystemService(LocationManager::class.java)
        if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled
        return lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }

    fun usoPermesso(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val modo = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return modo == AppOpsManager.MODE_ALLOWED
    }

    fun notificheAttive(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    fun senzaRisparmioBatteria(ctx: Context) =
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    /** Schermo da tablet (lato corto di almeno 600 dp): la posizione parte spenta. */
    fun tablet(ctx: Context) = ctx.resources.configuration.smallestScreenWidthDp >= 600

    fun protezioni(ctx: Context) = mapOf(
        ADMIN to adminAttivo(ctx),
        ACCESSIBILITA to accessibilitaAttiva(ctx),
        POSIZIONE to (posizionePermessa(ctx) && posizioneSempre(ctx) && posizioneAccesa(ctx)),
        USO to usoPermesso(ctx),
        NOTIFICHE to notificheAttive(ctx),
    )

    /** Schermata iniziale e app per telefonare (cambia con la marca): non contano e non si bloccano mai. */
    fun avvio(ctx: Context): Set<String> =
        ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet() +
            setOfNotNull(ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage) + emergenza(ctx)

    const val TASTIERA_EMERGENZA = "com.android.phone.EmergencyDialer.DIAL"

    /** Può telefonare: senza, il pulsante di emergenza non avrebbe senso. */
    fun telefona(ctx: Context) = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

    /**
     * App di sistema con cui si chiama, anche in emergenza: cambiano con la marca (su Huawei è
     * «Contatti») e nessuna regola le blocca mai. Solo di sistema: un'app scaricata che dichiara
     * di telefonare resta soggetta ai limiti.
     */
    fun emergenza(ctx: Context): Set<String> {
        val numero = Uri.parse("tel:112")
        return listOf(
            Intent(Intent.ACTION_DIAL, numero),
            Intent(TASTIERA_EMERGENZA),
            Intent("android.intent.action.DIAL_EMERGENCY"),
            Intent("android.intent.action.CALL_EMERGENCY", numero),
        ).flatMap { ctx.packageManager.queryIntentActivities(it, 0) }
            .map { it.activityInfo }
            .filter { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .map { it.packageName }.toSet()
    }

    /**
     * Le app di questo telefono per impostazioni, dettagli delle app e disinstallazione: cambiano
     * con marca e modello, quindi si chiedono ad Android. Solo app di sistema: un'app qualsiasi
     * che si dichiara «impostazioni» non deve sfuggire ai limiti.
     */
    fun impostazioni(ctx: Context): Set<String> {
        val app = Uri.parse("package:${ctx.packageName}")
        return listOf(
            Intent(Settings.ACTION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Intent.ACTION_DELETE, app),
        ).flatMap { ctx.packageManager.queryIntentActivities(it, 0) }
            .map { it.activityInfo }
            .filter { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .map { it.packageName }.toSet()
    }

    /** App con un'icona, tranne quelle che non si bloccano mai (telefono, impostazioni, questa). */
    fun appInstallate(ctx: Context): List<Pair<String, String>> {
        val escluse = avvio(ctx) + tastiere(ctx) + impostazioni(ctx) + Decisore.ESSENZIALI + ctx.packageName
        return ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.distinct().filter { it !in escluse }
            .map { it to nome(ctx, it) }.sortedBy { it.first }
    }

    fun tastiere(ctx: Context): Set<String> =
        ctx.getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }.toSet()

    fun nome(ctx: Context, pacchetto: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pacchetto, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pacchetto
    }

    fun inizioOggi(zona: ZoneId = ZoneId.systemDefault()) =
        LocalDate.now(zona).atStartOfDay(zona).toInstant().toEpochMilli()

    /** Secondi in primo piano per app da mezzanotte; vuoto senza il permesso. */
    fun usoOggi(ctx: Context, adesso: Long = System.currentTimeMillis()): Map<String, Long> {
        if (!usoPermesso(ctx)) return emptyMap()
        val inizio = inizioOggi()
        val eventi = ArrayList<Evento>()
        val e = UsageEvents.Event()
        val lista = ctx.getSystemService(UsageStatsManager::class.java).queryEvents(inizio, adesso) ?: return emptyMap()
        while (lista.getNextEvent(e)) {
            val tipo = when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> Evento.Tipo.IN_PRIMO_PIANO
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> Evento.Tipo.IN_SECONDO_PIANO
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.KEYGUARD_SHOWN -> Evento.Tipo.SCHERMO_SPENTO
                else -> null
            } ?: continue
            eventi += Evento(e.packageName, tipo, e.timeStamp)
        }
        return Uso.secondi(eventi, inizio, adesso)
    }
}
