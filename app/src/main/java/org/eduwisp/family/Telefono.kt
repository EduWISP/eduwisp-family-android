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
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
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

    fun posizioneSempre(ctx: Context) = permesso(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun posizioneAccesa(ctx: Context) = ctx.getSystemService(LocationManager::class.java).isLocationEnabled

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

    /** App della schermata iniziale: non contano nel tempo d'uso e non si bloccano. */
    fun avvio(ctx: Context): Set<String> =
        ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()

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
