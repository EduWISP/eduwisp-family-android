// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.servizio

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import org.eduwisp.family.Archivio
import org.eduwisp.family.BuildConfig
import org.eduwisp.family.R
import org.eduwisp.family.Telefono
import org.eduwisp.family.api.Esito
import org.eduwisp.family.api.Posizione
import org.eduwisp.family.api.UsoApp
import org.eduwisp.family.filtro.Liste
import org.eduwisp.family.filtro.VpnFiltro
import org.eduwisp.family.regole.Decisore
import org.eduwisp.family.ui.MainActivity

/**
 * Servizio sempre attivo con notifica visibile (ADR-0024): dice al figlio che il controllo è
 * attivo e chi vede la posizione. Ogni [INTERVALLO_MS] invia posizione attuale, uso di oggi e
 * protezioni, e riceve le regole aggiornate.
 */
class ServizioControllo : Service(), LocationListener {
    private lateinit var archivio: Archivio
    private lateinit var filo: HandlerThread
    private lateinit var lavoro: Handler
    private var ultima: Location? = null
    private var inviata: Location? = null
    private var ultimoInvio = 0L
    private var inAscolto = false
    private var appInviate: List<Pair<String, String>>? = null
    private var aggiornamento: Aggiornamenti.Trovato? = null

    private val ciclo = object : Runnable {
        override fun run() {
            invia()
            lavoro.postDelayed(this, INTERVALLO_MS)
        }
    }

    /** Fino a quando (elapsedRealtime) un familiare segue la posizione in tempo reale. */
    private var vivoFino = 0L
    private val dalVivo: Boolean get() = SystemClock.elapsedRealtime() < vivoFino

    /**
     * Senza servizi Google non ci sono notifiche push: si chiede spesso se c'è una novità, più di
     * rado a schermo spento per risparmiare batteria.
     */
    private val sonda = object : Runnable {
        override fun run() {
            val acceso = getSystemService(PowerManager::class.java).isInteractive
            if (dalVivo) {
                invia()
            } else if (archivio.collegato) {
                if (inAscolto && vivoFino > 0) ascoltaPosizione() // finito: ritmo normale
                vivoFino = 0
                val r = archivio.api().novita()
                if (r is Esito.Ok && (r.valore.first != archivio.regole.versione || r.valore.second > 0)) invia()
            }
            lavoro.postDelayed(this, if (dalVivo) VIVO_MS else if (acceso) SONDA_MS else SONDA_SPENTO_MS)
        }
    }

    /** Ogni poche ore controlla se c'è un aggiornamento firmato; se c'è, lo tiene pronto e avvisa (via stato). */
    private val controlloAggiornamenti = object : Runnable {
        override fun run() {
            if (archivio.collegato) {
                try {
                    Aggiornamenti.controlla(this@ServizioControllo)?.let {
                        if (aggiornamento?.codice != it.codice) {
                            aggiornamento = it
                            invia()
                        }
                    }
                } catch (e: Exception) {
                    Log.i(TAG, "controllo aggiornamenti: ${e.message}")
                }
            }
            lavoro.postDelayed(this, CONTROLLO_AGG_MS)
        }
    }

    private fun aggiornaDalVivo(secondi: Int) {
        val prima = dalVivo
        vivoFino = if (secondi > 0 && archivio.regole.posizione) SystemClock.elapsedRealtime() + secondi * 1000L else if (prima) 1 else vivoFino
        if (dalVivo && !prima && inAscolto) ascoltaPosizione()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        archivio = Archivio(this)
        filo = HandlerThread("controllo").apply { start() }
        lavoro = Handler(filo.looper)
        canale(this)
        inPrimoPiano()
        ascoltaPosizione()
        lavoro.post(ciclo)
        lavoro.postDelayed(sonda, SONDA_MS)
        lavoro.postDelayed(controlloAggiornamenti, 30_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!archivio.collegato) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == AZIONE_ORA) {
            lavoro.removeCallbacks(ciclo)
            lavoro.post(ciclo)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        filo.quitSafely()
        super.onDestroy()
    }

    private fun inPrimoPiano() {
        val n = notifica(this, archivio)
        when {
            // Prima di Android 10 i servizi in primo piano non hanno un tipo.
            Build.VERSION.SDK_INT < 29 -> startForeground(NOTIFICA, n)
            archivio.regole.posizione && Telefono.posizionePermessa(this) -> startForeground(NOTIFICA, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            // Senza permesso di posizione il servizio resta attivo per regole e protezioni.
            Build.VERSION.SDK_INT >= 34 -> startForeground(NOTIFICA, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else -> startForeground(NOTIFICA, n)
        }
    }

    @SuppressLint("MissingPermission")
    private fun ascoltaPosizione() {
        if (!archivio.regole.posizione || !Telefono.posizionePermessa(this)) return
        inAscolto = true
        val lm = getSystemService(LocationManager::class.java)
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (p in lm.allProviders) {
                lm.getLastKnownLocation(p)?.let(::onLocationChanged)
                // Una nuova richiesta sostituisce la precedente dello stesso ascoltatore.
                lm.requestLocationUpdates(p, if (dalVivo) 5_000L else 60_000L, if (dalVivo) 0f else 25f, this, filo.looper)
            }
        }
    }

    /** Il familiare può accendere o spegnere la posizione di questo dispositivo: GPS solo se serve. */
    private fun aggiornaAscolto() {
        val serve = archivio.regole.posizione && Telefono.posizionePermessa(this)
        if (serve == inAscolto) return
        try {
            if (serve) {
                inPrimoPiano()
                ascoltaPosizione()
            } else {
                getSystemService(LocationManager::class.java).removeUpdates(this)
                inAscolto = false
                ultima = null
                inviata = null
                inPrimoPiano()
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "posizione: ${e.message}")
        } catch (e: SecurityException) {
            Log.w(TAG, "posizione: ${e.message}")
        }
    }

    override fun onLocationChanged(location: Location) {
        val prima = ultima
        // La più precisa tra le recenti (meno di 2 minuti di differenza).
        if (prima == null || location.time - prima.time > (if (dalVivo) 15_000 else 120_000) || location.accuracy <= prima.accuracy) {
            ultima = location
        }
        // Spostamento sensibile: invio subito, ma non più di uno al minuto.
        val spostata = inviata?.let { location.distanceTo(it) > 150 } ?: true
        if (spostata && System.currentTimeMillis() - ultimoInvio > 60_000) {
            lavoro.removeCallbacks(ciclo)
            lavoro.post(ciclo)
        }
    }

    @Deprecated("Solo per le versioni vecchie di Android")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit

    override fun onProviderEnabled(provider: String) = Unit

    override fun onProviderDisabled(provider: String) = Unit

    private fun invia() {
        if (!archivio.collegato) return
        ultimoInvio = System.currentTimeMillis()
        val regole = archivio.regole
        val avvio = Telefono.avvio(this)
        val uso = Telefono.usoOggi(this)
            .filterKeys { it !in Decisore.ESSENZIALI && it !in avvio }
            .map { (p, s) -> UsoApp(p, Telefono.nome(this, p), s) }
        val posizione = ultima?.takeIf { regole.posizione && Telefono.posizioneAccesa(this) }
            ?.let { Posizione(it.latitude, it.longitude, if (it.hasAccuracy()) it.accuracy.toInt() else null) }
        // Durante la prima configurazione non si segnalano protezioni spente.
        val protezioni = if (archivio.configurato) Telefono.protezioni(this) else emptyMap()
        val app = Telefono.appInstallate(this)
        val agg = aggiornamento?.let { it.versione to it.sicurezza }
        when (val r = archivio.api().stato(posizione, uso, protezioni, BuildConfig.VERSION_NAME, app.takeIf { it != appInviate }, Telefono.statoChiamate(this), agg)) {
            is Esito.Ok -> {
                appInviate = app
                archivio.regole = r.valore
                // Da device owner: restrizioni e permessi seguono le regole (ADR-0039).
                Proprietario.applica(this, archivio)
                // Filtro web (ADR-0042): liste cambiate, poi la VPN rilegge le regole.
                Liste.aggiorna(this, archivio.server, archivio.token, r.valore.filtroWeb)
                VpnFiltro.allinea(this, r.valore.filtroWeb.attivo)
                // Il genitore ha autorizzato proprio la versione pronta e verificata: la si installa.
                aggiornamento?.let { if (r.valore.aggiornamentoAutorizzato == it.versione) Aggiornamenti.installa(this, it.file) }
                aggiornaAscolto()
                aggiornaDalVivo(r.valore.dalVivo)
                val pausa = System.currentTimeMillis() - archivio.ultimoContatto
                // Dispositivo rimasto acceso ma muto: forse il risparmio batteria ferma l'app.
                if (archivio.ultimoContatto > 0 && pausa > SILENZIO_MS && SystemClock.elapsedRealtime() > pausa) {
                    archivio.batteriaConsigliata = true
                }
                archivio.ultimoContatto = System.currentTimeMillis()
                if (posizione != null) inviata = ultima
                getSystemService(NotificationManager::class.java).notify(NOTIFICA, notifica(this, archivio, dalVivo))
                sendBroadcast(Intent(AGGIORNATE).setPackage(packageName))
            }
            is Esito.Errore -> Log.w(TAG, "stato: ${r.codice} ${r.messaggio}")
            is Esito.Rete -> Log.i(TAG, "stato: rete ${r.motivo}")
        }
    }

    companion object {
        private const val TAG = "EduWispFamily"
        const val INTERVALLO_MS = 2 * 60_000L
        private const val CONTROLLO_AGG_MS = 6 * 60 * 60_000L
        private const val SONDA_MS = 20_000L
        private const val SONDA_SPENTO_MS = 60_000L
        private const val VIVO_MS = 10_000L
        private const val SILENZIO_MS = 20 * 60_000L
        const val NOTIFICA = 1
        const val CANALE = "controllo"
        const val CANALE_PREAVVISO = "preavviso"
        const val NOTIFICA_PREAVVISO = 2
        const val AZIONE_ORA = "org.eduwisp.family.AGGIORNA"
        const val AGGIORNATE = "org.eduwisp.family.REGOLE_AGGIORNATE"

        fun avvia(ctx: Context, subito: Boolean = false) {
            if (!Archivio(ctx).collegato) return
            val i = Intent(ctx, ServizioControllo::class.java)
            if (subito) i.action = AZIONE_ORA
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (e: IllegalStateException) {
                // Avvio in background non consentito: riproverà il Guardiano o il riavvio.
                Log.w(TAG, "avvio del servizio: ${e.message}")
            } catch (e: SecurityException) {
                Log.w(TAG, "avvio del servizio: ${e.message}")
            }
        }

        fun canale(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return // i canali arrivano con Android 8
            val c = NotificationChannel(CANALE, ctx.getString(R.string.canale_controllo), NotificationManager.IMPORTANCE_LOW)
            c.description = ctx.getString(R.string.canale_controllo_descrizione)
            c.setShowBadge(false)
            // Importanza alta: il preavviso compare sopra l'app in uso, non solo nella tendina.
            val p = NotificationChannel(CANALE_PREAVVISO, ctx.getString(R.string.canale_preavviso), NotificationManager.IMPORTANCE_HIGH)
            p.description = ctx.getString(R.string.canale_preavviso_descrizione)
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(c, p))
        }

        /** Notifica a comparsa: tra poco l'app (o il dispositivo) si ferma. */
        fun preavviso(ctx: Context, testo: String) {
            canale(ctx)
            val apri = PendingIntent.getActivity(
                ctx,
                1,
                Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            @Suppress("DEPRECATION")
            val base = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(ctx, CANALE_PREAVVISO)
            } else {
                Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
            }
            // La notifica sparisce da sola alla scadenza solo da Android 8 (sul 7 resta finché non la si tocca).
            if (Build.VERSION.SDK_INT >= 26) base.setTimeoutAfter(Guardiano.PREAVVISO_S * 1000)
            val n = base
                .setSmallIcon(R.drawable.ic_notifica)
                .setContentTitle(ctx.getString(R.string.preavviso_titolo))
                .setContentText(testo)
                .setStyle(Notification.BigTextStyle().bigText(testo + "\n" + ctx.getString(R.string.preavviso_consiglio)))
                .setContentIntent(apri)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build()
            try {
                ctx.getSystemService(NotificationManager::class.java).notify(NOTIFICA_PREAVVISO, n)
            } catch (e: SecurityException) {
                Log.w(TAG, "preavviso: ${e.message}") // notifiche non permesse
            }
        }

        /** Mai nascosta: chi vede la posizione e se è condivisa. */
        fun notifica(ctx: Context, archivio: Archivio, dalVivo: Boolean = false): Notification {
            val r = archivio.regole
            val chi = r.familiari.joinToString(", ").ifBlank { ctx.getString(R.string.i_tuoi_familiari) }
            val testo = if (dalVivo) {
                ctx.getString(R.string.notifica_dal_vivo, chi)
            } else if (r.posizione) {
                ctx.getString(R.string.notifica_posizione, chi)
            } else {
                ctx.getString(R.string.notifica_senza_posizione, chi)
            }
            val apri = PendingIntent.getActivity(
                ctx,
                0,
                Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            @Suppress("DEPRECATION")
            val base = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(ctx, CANALE)
            } else {
                Notification.Builder(ctx).setPriority(Notification.PRIORITY_LOW)
            }
            val b = base
                .setSmallIcon(R.drawable.ic_notifica)
                .setContentTitle(ctx.getString(R.string.notifica_titolo))
                .setContentText(testo)
                .setStyle(Notification.BigTextStyle().bigText(testo))
                .setContentIntent(apri)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
            if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            return b.build()
        }
    }
}
