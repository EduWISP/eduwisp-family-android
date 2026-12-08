// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.servizio

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.eduwisp.family.Archivio
import org.eduwisp.family.R
import org.eduwisp.family.Telefono
import org.eduwisp.family.regole.Decisore
import org.eduwisp.family.regole.Motivo
import org.eduwisp.family.regole.Protezione
import org.eduwisp.family.ui.BloccoActivity
import org.eduwisp.family.ui.MainActivity
import java.time.Instant
import java.time.LocalTime

/**
 * Servizio di accessibilità (ADR-0024). Due compiti, dichiarati al figlio nella descrizione:
 * 1. applica le regole: se l'app in primo piano non è consentita adesso, torna alla schermata
 *    iniziale e mostra perché;
 * 2. protegge l'app: copre con il PIN del familiare le schermate da cui si potrebbe toglierla.
 *
 * Legge solo il nome dell'app in primo piano e, nelle Impostazioni, i testi della schermata.
 * Non registra né invia ciò che il figlio scrive o legge.
 */
class Guardiano : AccessibilityService() {
    private lateinit var archivio: Archivio
    private val principale = Handler(Looper.getMainLooper())
    private var attuale: String? = null
    private var ascolta = false
    private var avvio: Set<String> = emptySet()
    private var impostazioni: Set<String> = Protezione.IMPOSTAZIONI
    private var ultimoControlloTesti = 0L
    private var tastiere: Set<String> = emptySet()
    private val schermo = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) =
            if (intent.action == Intent.ACTION_SCREEN_OFF) Conteggio.passaA(context, null) else conta(inPrimoPiano())
    }

    private fun inPrimoPiano(): String? = rootInActiveWindow?.packageName?.toString()

    /** Tastiere e barra di sistema stanno sopra l'app che si sta usando: non la interrompono. */
    private fun conta(pacchetto: String?) {
        if (pacchetto != null && pacchetto != "com.android.systemui" && pacchetto !in tastiere) Conteggio.passaA(this, pacchetto)
    }
    /** Pacchetto (o «tutto») → istante previsto del blocco già annunciato: un solo preavviso. */
    private val preavvisati = mutableMapOf<String, Long>()
    private val puntuale = Runnable { attuale?.let(::controllaApp) }
    private val nomi by lazy {
        Protezione.NOMI + getString(R.string.app_name) + packageManager.getApplicationLabel(applicationInfo).toString()
    }

    private val ricontrollo = object : Runnable {
        override fun run() {
            if (getSystemService(PowerManager::class.java).isInteractive) conta(inPrimoPiano())
            attuale?.let(::controllaApp)
            principale.postDelayed(this, 30_000)
        }
    }

    override fun onServiceConnected() {
        archivio = Archivio(this)
        // Schermata iniziale e tastiere: non si bloccano mai.
        val delTelefono = Telefono.impostazioni(this)
        impostazioni = Protezione.IMPOSTAZIONI + delTelefono
        tastiere = Telefono.tastiere(this)
        avvio = Telefono.avvio(this) + tastiere + delTelefono
        val filtro = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }
        registerReceiver(schermo, filtro) // solo avvisi del sistema
        ascolta = true
        conta(inPrimoPiano())
        ServizioControllo.avvia(this)
        // Durante la configurazione si torna subito all'app, senza cercarla con «Indietro».
        if (archivio.collegato && !archivio.configurato) MainActivity.riporta(this)
        principale.postDelayed(ricontrollo, 30_000)
    }

    override fun onDestroy() {
        if (ascolta) unregisterReceiver(schermo)
        ascolta = false
        Conteggio.passaA(this, null)
        principale.removeCallbacks(ricontrollo)
        principale.removeCallbacks(puntuale)
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!::archivio.isInitialized || !archivio.collegato) return
        val pacchetto = event.packageName?.toString() ?: return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) conta(pacchetto)
        if (pacchetto == packageName) return

        if (pacchetto in impostazioni) {
            val adesso = System.currentTimeMillis()
            // I cambi di contenuto arrivano a raffica: al massimo un controllo ogni 300 ms.
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && adesso - ultimoControlloTesti < 300) return
            ultimoControlloTesti = adesso
            if (archivio.protetta && !archivio.sbloccato() &&
                Protezione.daProteggere(pacchetto, testi(rootInActiveWindow), nomi, impostazioni)
            ) {
                Log.i(TAG, "schermata protetta: $pacchetto")
                // La schermata del PIN copre le impostazioni; senza PIN si torna alla Home.
                startActivity(BloccoActivity.pin(this))
                return
            }
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pacchetto != "com.android.systemui") {
            attuale = pacchetto
            controllaApp(pacchetto)
        }
    }

    private fun controllaApp(pacchetto: String) {
        val regole = archivio.regole
        if (Decisore.esente(pacchetto, regole, avvio)) return
        val uso = Telefono.usoOggi(this)
        val motivo = Decisore.valuta(
            pacchetto,
            regole,
            uso,
            LocalTime.now(),
            Instant.now(),
            avvio,
            conIcona = packageManager.getLaunchIntentForPackage(pacchetto) != null,
        )
        if (motivo == null) {
            preavviso(pacchetto, Decisore.primaDelBlocco(pacchetto, regole, uso, LocalTime.now(), avvio))
            return
        }
        Log.i(TAG, "bloccata $pacchetto: $motivo")
        // L'avviso al genitore parte subito, senza aspettare il prossimo invio.
        if (motivo == Motivo.NUOVA) ServizioControllo.avvia(this, subito = true)
        // La schermata di blocco copre l'app e spiega il perché; il suo tasto porta alla Home.
        attuale = null
        startActivity(BloccoActivity.blocco(this, motivo, Telefono.nome(this, pacchetto), pacchetto))
    }

    /**
     * Due minuti prima del blocco una notifica a comparsa avvisa il figlio, che può salvare o
     * chiedere altro tempo. Vicino alla scadenza si ricontrolla nel momento giusto, non ogni 30 s.
     */
    private fun preavviso(pacchetto: String, prima: Pair<Long, Motivo>?) {
        principale.removeCallbacks(puntuale)
        val (secondi, motivo) = prima ?: return
        if (secondi > PREAVVISO_S) {
            // Il ricontrollo ogni 30 s arriverebbe in ritardo: si torna a guardare a 2 minuti esatti.
            if (secondi <= PREAVVISO_S + 30) principale.postDelayed(puntuale, (secondi - PREAVVISO_S) * 1000)
            return
        }
        // Il blocco arriva puntuale, non al prossimo ricontrollo.
        principale.postDelayed(puntuale, secondi * 1000 + 500)
        val chiave = if (motivo == Motivo.LIMITE_APP) pacchetto else motivo.name
        val previsto = System.currentTimeMillis() / 1000 + secondi
        // Stesso blocco già annunciato (entro un minuto): niente doppioni. Con tempo extra si riavvisa.
        preavvisati[chiave]?.let { if (kotlin.math.abs(it - previsto) < 60) return }
        preavvisati[chiave] = previsto
        val minuti = ((secondi + 59) / 60).toInt()
        val testo = when (motivo) {
            Motivo.LIMITE_APP -> resources.getQuantityString(R.plurals.preavviso_app, minuti, minuti, Telefono.nome(this, pacchetto))
            Motivo.NOTTE -> resources.getQuantityString(R.plurals.preavviso_notte, minuti, minuti)
            else -> resources.getQuantityString(R.plurals.preavviso_oggi, minuti, minuti)
        }
        ServizioControllo.preavviso(this, testo)
    }

    private fun testi(radice: AccessibilityNodeInfo?, max: Int = 400): List<String> {
        val esito = ArrayList<String>()
        val coda = ArrayDeque<AccessibilityNodeInfo>()
        radice?.let(coda::add)
        while (coda.isNotEmpty() && esito.size < max) {
            val n = coda.removeFirst()
            n.text?.let { esito += it.toString() }
            n.contentDescription?.let { esito += it.toString() }
            for (i in 0 until n.childCount) n.getChild(i)?.let(coda::add)
        }
        return esito
    }

    companion object {
        private const val TAG = "EduWispGuardiano"

        /** Con l'indicazione della voce da evidenziare, per i dispositivi che la seguono. */
        /** Secondi di preavviso prima che un'app venga fermata. */
        const val PREAVVISO_S = 120L

        fun apriImpostazioni(ctx: Context): Intent {
            val voce = ComponentName(ctx, Guardiano::class.java).flattenToString()
            val chiave = ":settings:fragment_args_key"
            return Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(chiave, voce)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(chiave, voce) })
        }
    }
}
