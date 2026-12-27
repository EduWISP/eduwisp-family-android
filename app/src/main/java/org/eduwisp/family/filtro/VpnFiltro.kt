// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.filtro

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import org.eduwisp.family.Archivio
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Filtro web per età (ADR-0042): VPN **locale** che riceve solo le richieste DNS (verso un
 * server finto, [DNS_FINTO]). Il resto del traffico non entra nella VPN e non si legge. Le
 * richieste consentite vanno al server DNS della rete, quelle bloccate ricevono «inesistente».
 * Nessuna cronologia: al server della famiglia arrivano solo i tentativi bloccati.
 */
class VpnFiltro : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private var lettore: Thread? = null
    private var lavoro: ExecutorService = Executors.newFixedThreadPool(4)
    @Volatile private var filtro = FiltroWeb()
    @Volatile private var liste: Map<String, Bloom> = emptyMap()
    private val ultimiAvvisi = ConcurrentHashMap<String, Long>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == AZIONE_FERMA) {
            ferma()
            stopSelf()
            return START_NOT_STICKY
        }
        ricarica()
        if (!filtro.attivo) {
            ferma()
            stopSelf()
            return START_NOT_STICKY
        }
        if (tun == null) avvia()
        return START_STICKY
    }

    private fun ricarica() {
        val archivio = Archivio(this)
        filtro = if (archivio.collegato) archivio.regole.filtroWeb else FiltroWeb()
        liste = Liste.carica(this, filtro)
    }

    private fun avvia() {
        val b = Builder()
            .setSession("EduWISP")
            .addAddress(INDIRIZZO, 32)
            .addDnsServer(DNS_FINTO)
            .addRoute(DNS_FINTO, 32)
            .setBlocking(true)
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        tun = try {
            b.establish()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "VPN: ${e.message}")
            null
        } catch (e: SecurityException) {
            Log.w(TAG, "VPN: ${e.message}")
            null
        } ?: return
        inFunzione = true
        val fd = tun!!.fileDescriptor
        lettore = Thread({ leggi(FileInputStream(fd), FileOutputStream(fd)) }, "filtro-web").apply { start() }
    }

    private fun leggi(entrata: FileInputStream, uscita: FileOutputStream) {
        val buf = ByteArray(32767)
        while (!Thread.currentThread().isInterrupted) {
            val n = try {
                entrata.read(buf)
            } catch (e: IOException) {
                break
            }
            if (n <= 0) continue
            val udp = Ip.leggi(buf, n) ?: continue
            if (udp.portaDestinazione != 53) continue
            lavoro.execute {
                val risposta = rispondi(udp.dati) ?: return@execute
                val pacchetto = Ip.risposta(udp, risposta)
                try {
                    synchronized(uscita) { uscita.write(pacchetto) }
                } catch (e: IOException) {
                    Log.i(TAG, "VPN: ${e.message}")
                }
            }
        }
    }

    private fun rispondi(richiesta: ByteArray): ByteArray? {
        val d = Dns.domanda(richiesta) ?: return inoltra(richiesta)
        return when (val decisione = decidi(d.nome, filtro, liste)) {
            Decisione.Consenti -> inoltra(richiesta)
            Decisione.Inesistente -> Dns.risposta(richiesta, d, 3)
            is Decisione.Blocca -> {
                bloccato(normalizza(d.nome), decisione.categoria)
                Dns.risposta(richiesta, d, 3)
            }
            is Decisione.Riscrivi -> {
                if (d.tipo != Dns.A && d.tipo != Dns.AAAA) return Dns.risposta(richiesta, d, 0)
                val r = inoltra(Dns.richiesta(d.id, decisione.verso, d.tipo)) ?: return null
                Dns.alias(richiesta, d, decisione.verso, Dns.indirizzi(r, r.size, d.tipo))
            }
        }
    }

    /** Al server DNS della rete sottostante, fuori dalla VPN. */
    private fun inoltra(richiesta: ByteArray): ByteArray? {
        val server = serverDns()
        DatagramSocket().use { s ->
            // Fuori dalla VPN: va sulla rete sottostante.
            protect(s)
            s.soTimeout = 5_000
            for (ip in server) {
                try {
                    s.send(DatagramPacket(richiesta, richiesta.size, InetSocketAddress(ip, 53)))
                    val buf = ByteArray(4096)
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    return buf.copyOf(p.length)
                } catch (e: IOException) {
                    Log.i(TAG, "DNS ${ip.hostAddress}: ${e.message}")
                }
            }
        }
        return null
    }

    private fun serverDns(): List<InetAddress> {
        val cm = getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val c = cm.getNetworkCapabilities(n) ?: continue
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            val dns = cm.getLinkProperties(n)?.dnsServers.orEmpty()
            if (dns.isNotEmpty()) return dns
        }
        // Nessuna rete con un server DNS noto: un risolutore pubblico che non tiene registri.
        return listOf(InetAddress.getByName("9.9.9.9"))
    }

    /** Notifica al figlio e avviso al genitore, al massimo una volta all'ora per sito. */
    private fun bloccato(sito: String, categoria: String) {
        if (categoria == FiltroWeb.DOH) return // il DNS cifrato dei browser: niente avvisi
        if (categoria in filtro.silenziose) return // pubblicità: niente notifiche né tentativi
        val adesso = System.currentTimeMillis()
        val prima = ultimiAvvisi[sito]
        if (prima != null && adesso - prima < AVVISO_OGNI_MS) return
        ultimiAvvisi[sito] = adesso
        val nome = filtro.nomiCategorie[categoria]?.let { nomeCategoria(this, categoria, it) }
            ?: getString(org.eduwisp.family.R.string.categoria_genitore)
        AvvisoSito.mostra(this, sito, nome)
        Archivio(this).api().sitoBloccato(sito, categoria)
    }

    private fun ferma() {
        inFunzione = false
        lettore?.interrupt()
        lettore = null
        try {
            tun?.close()
        } catch (e: IOException) {
            Log.i(TAG, "VPN: ${e.message}")
        }
        tun = null
    }

    override fun onRevoke() {
        ferma()
        super.onRevoke()
    }

    override fun onDestroy() {
        ferma()
        lavoro.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "EduWispFamily"
        private const val INDIRIZZO = "10.111.222.1"
        const val DNS_FINTO = "10.111.222.2"
        private const val AZIONE_FERMA = "org.eduwisp.family.FERMA_FILTRO"
        private const val AVVISO_OGNI_MS = 60 * 60_000L

        /** Vero mentre la VPN del filtro è in funzione: è la protezione `web_filter`. */
        @Volatile var inFunzione = false
            private set

        /** Il figlio (o il device owner) ha già dato il permesso per la VPN. */
        fun permessa(ctx: Context) = prepare(ctx) == null

        /** Avvia, ricarica le regole o ferma il filtro secondo le regole correnti. */
        fun allinea(ctx: Context, attivo: Boolean) {
            try {
                if (attivo && permessa(ctx)) {
                    ctx.startService(Intent(ctx, VpnFiltro::class.java))
                } else if (!attivo && inFunzione) {
                    ctx.startService(Intent(ctx, VpnFiltro::class.java).setAction(AZIONE_FERMA))
                }
            } catch (e: IllegalStateException) {
                Log.w(TAG, "filtro web: ${e.message}")
            }
        }
    }
}
