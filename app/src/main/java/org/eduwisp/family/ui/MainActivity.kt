// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.eduwisp.family.Archivio
import org.eduwisp.family.BuildConfig
import org.eduwisp.family.R
import org.eduwisp.family.Telefono
import org.eduwisp.family.api.Esito
import org.eduwisp.family.filtro.VpnFiltro
import org.eduwisp.family.regole.CollegaQr
import org.eduwisp.family.regole.Decisore
import org.eduwisp.family.servizio.Guardiano
import org.eduwisp.family.servizio.Proprietario
import org.eduwisp.family.servizio.ServizioControllo
import java.util.concurrent.Executors

/** Stato mostrato dalle schermate, ricalcolato a ogni ritorno nell'app. */
data class Stato(
    val collegato: Boolean,
    val haPin: Boolean,
    val configurato: Boolean,
    val regole: org.eduwisp.family.regole.Regole,
    val permessi: Map<Permesso, Boolean>,
    val usoOggi: List<Pair<String, Long>>,
    val usoTotale: Long,
    /** Parte di [usoTotale] fatta sugli altri dispositivi. */
    val usoAltrove: Long,
    val rimanenti: Long?,
    val ultimoContatto: Long,
    val rimozioneConPin: Boolean,
    val pinDelGenitore: Boolean,
    val batteriaConsigliata: Boolean,
    val server: String,
)

enum class Permesso { NOTIFICHE, POSIZIONE, POSIZIONE_SEMPRE, ACCESSIBILITA, AMMINISTRATORE, BATTERIA, CHIAMATE, FILTRO_WEB }

class MainActivity : ComponentActivity() {
    private val archivio by lazy { Archivio(this) }
    private val stato = mutableStateOf<Stato?>(null)
    private val attesa = mutableStateOf(false)
    private val lavoro = Executors.newSingleThreadExecutor()

    private val permessiAndroid = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ricalcola() }

    private val ruolo = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        ServizioControllo.avvia(this, subito = true)
        ricalcola()
    }

    private val qr = registerForActivityResult(ScanContract()) { r ->
        val testo = r.contents ?: return@registerForActivityResult // annullato
        val letto = CollegaQr.leggi(testo, BuildConfig.DEBUG)
        if (letto == null) {
            avviso(getString(R.string.qr_non_valido))
        } else {
            collega(letto.first, letto.second)
            // La fotocamera serviva solo per questo: il permesso si restituisce.
            if (Build.VERSION.SDK_INT >= 33) revokeSelfPermissionOnKill(Manifest.permission.CAMERA)
        }
    }

    private fun collega(server: String, codice: String) {
        archivio.server = server
        ErroreCollega.testo = null
        // L'errore resta scritto sulla schermata, con il server usato: un toast si perde (ADR-0035).
        val errore = { motivo: String -> ErroreCollega.testo = getString(R.string.collega_fallito, motivo, server.removePrefix("https://")) }
        inSottofondo({ archivio.api().collega(codice, Build.MODEL, BuildConfig.VERSION_NAME, Telefono.tablet(this)) }, errore) { c ->
            archivio.token = c.token
            inSottofondo({ archivio.api().regole() }) { archivio.regole = it }
        }
    }

    private val aggiornate = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = ricalcola()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ServizioControllo.canale(this)
        setContent {
            Tema {
                stato.value?.let { FamilyApp(it, attesa.value, azioni) }
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onStart() {
        super.onStart()
        val filtro = IntentFilter(ServizioControllo.AGGIORNATE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(aggiornate, filtro, RECEIVER_NOT_EXPORTED) else registerReceiver(aggiornate, filtro)
    }

    override fun onStop() {
        unregisterReceiver(aggiornate)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Telefono appena preparato con il QR del genitore: ci si collega da soli (ADR-0039).
        archivio.collegaInAttesa?.let { testo ->
            archivio.collegaInAttesa = null
            if (!archivio.collegato) CollegaQr.leggi(testo, BuildConfig.DEBUG)?.let { collega(it.first, it.second) }
        }
        ricalcola()
        if (archivio.collegato && archivio.configurato) ServizioControllo.avvia(this)
    }

    override fun onDestroy() {
        lavoro.shutdown()
        super.onDestroy()
    }

    private fun permessi(): Map<Permesso, Boolean> = mapOf(
        Permesso.NOTIFICHE to Telefono.notificheAttive(this),
        Permesso.POSIZIONE to (Telefono.posizionePermessa(this) && Telefono.posizioneAccesa(this)),
        Permesso.POSIZIONE_SEMPRE to Telefono.posizioneSempre(this),
        Permesso.ACCESSIBILITA to Telefono.accessibilitaAttiva(this),
        Permesso.AMMINISTRATORE to Telefono.adminAttivo(this),
        Permesso.BATTERIA to Telefono.senzaRisparmioBatteria(this),
        // Dove non si può bloccare non c'è niente da attivare: il genitore lo legge nella sua app.
        Permesso.CHIAMATE to (Telefono.statoChiamate(this) != Telefono.CHIAMATE_DA_ATTIVARE),
        Permesso.FILTRO_WEB to VpnFiltro.permessa(this),
    )

    private fun ricalcola() {
        val regole = archivio.regole
        val avvio = Telefono.avvio(this) + Telefono.tastiere(this) + Telefono.impostazioni(this)
        val uso = Telefono.usoOggi(this).filterKeys { !Decisore.esente(it, regole, avvio) }
        // Con il solo limite del dispositivo si mostra soltanto il tempo usato qui.
        val soloQui = regole.limiteGiornaliero == null && regole.limiteDispositivo != null
        stato.value = Stato(
            collegato = archivio.collegato,
            haPin = archivio.haPin,
            configurato = archivio.configurato,
            regole = regole,
            permessi = permessi(),
            usoOggi = uso.entries.filter { it.value >= 60 }.sortedByDescending { it.value }.take(8).map { Telefono.nome(this, it.key) to it.value },
            usoTotale = if (soloQui) Decisore.usoDispositivo(uso, regole, avvio) else Decisore.usoTotale(uso, regole, avvio),
            usoAltrove = if (soloQui) 0 else regole.usoAltri.filterKeys { !Decisore.esente(it, regole, avvio) }.values.sum(),
            rimanenti = Decisore.rimanenti(uso, regole, avvio),
            ultimoContatto = archivio.ultimoContatto,
            rimozioneConPin = archivio.rimozioneConPin,
            pinDelGenitore = archivio.pinDelGenitore,
            batteriaConsigliata = archivio.batteriaConsigliata && !Telefono.senzaRisparmioBatteria(this),
            server = archivio.server,
        )
    }

    private fun avviso(testo: String) = Toast.makeText(this, testo, Toast.LENGTH_LONG).show()

    private fun <T> inSottofondo(chiamata: () -> Esito<T>, errore: (String) -> Unit = ::avviso, ok: (T) -> Unit) {
        attesa.value = true
        lavoro.execute {
            val r = chiamata()
            runOnUiThread {
                attesa.value = false
                when (r) {
                    is Esito.Ok -> ok(r.valore)
                    is Esito.Errore -> errore(r.messaggio)
                    is Esito.Rete -> errore(getString(R.string.errore_rete))
                }
                ricalcola()
            }
        }
    }

    /**
     * Apre la prima schermata che il dispositivo ha: non tutte le marche e versioni accettano la
     * pagina della singola app (Android 7 non la ha per i dati di utilizzo).
     */
    private fun apri(vararg schermate: Intent) {
        for (i in schermate.toList() + Intent(Settings.ACTION_SETTINGS)) {
            try {
                startActivity(i)
                return
            } catch (e: android.content.ActivityNotFoundException) {
                Log.i("EduWispFamily", "schermata assente: ${i.action}")
            } catch (e: SecurityException) {
                Log.i("EduWispFamily", "schermata non consentita: ${i.action}")
            }
        }
    }

    companion object {
        fun riporta(ctx: Context) = ctx.startActivity(
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    private val azioni = Azioni(
        collega = ::collega,
        inquadra = {
            qr.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false)
                    .setOrientationLocked(false).setPrompt(getString(R.string.qr_inquadra)),
            )
        },
        nuovoPin = { pin ->
            attesa.value = true
            lavoro.execute {
                archivio.impostaPin(pin) // PBKDF2: fuori dal thread dell'interfaccia
                runOnUiThread {
                    attesa.value = false
                    ricalcola()
                }
            }
        },
        chiediPermesso = { p ->
            when (p) {
                Permesso.NOTIFICHE -> if (Build.VERSION.SDK_INT >= 33) {
                    permessiAndroid.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                } else if (Build.VERSION.SDK_INT < 26) {
                    apri(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                } else {
                    apri(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                }
                Permesso.POSIZIONE -> if (Telefono.posizionePermessa(this)) {
                    apri(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                } else {
                    permessiAndroid.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
                Permesso.POSIZIONE_SEMPRE -> if (Build.VERSION.SDK_INT >= 29) permessiAndroid.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                Permesso.ACCESSIBILITA -> apri(Guardiano.apriImpostazioni(this))
                Permesso.AMMINISTRATORE -> apri(
                    Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, Telefono.amministratore(this))
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_spiegazione)),
                )
                Permesso.FILTRO_WEB -> VpnService.prepare(this)?.let { ruolo.launch(it) } ?: ServizioControllo.avvia(this, subito = true)
                Permesso.CHIAMATE -> if (Build.VERSION.SDK_INT >= 29) {
                    ruolo.launch(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_CALL_REDIRECTION))
                }
                Permesso.BATTERIA -> apri(
                    @SuppressLint("BatteryLife")
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                )
            }
        },
        impostazioniApp = { apri(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) },
        fineConfigurazione = {
            archivio.configurato = true
            ServizioControllo.avvia(this, subito = true)
            ricalcola()
        },
        aggiorna = { inSottofondo({ archivio.api().regole() }) { archivio.regole = it } },
        tempoExtra = { minuti, nota ->
            inSottofondo({ archivio.api().tempoExtra(minuti, nota) }) { avviso(getString(R.string.extra_inviata)) }
        },
        chiediRimozione = {
            inSottofondo({ archivio.api().chiediRimozione() }) {
                archivio.regole = it
                avviso(getString(R.string.rimozione_inviata))
            }
        },
        consensoPosizione = { si -> inSottofondo({ archivio.api().consensoPosizione(si) }) { archivio.regole = it } },
        verificaPin = { pin -> archivio.verificaPin(pin) },
        attesaPin = { archivio.attesaPinMs() },
        pinCorto = { archivio.pinCorto },
        sbloccaImpostazioni = {
            archivio.sbloccatoFino = System.currentTimeMillis() + Archivio.SBLOCCO_MS
            avviso(getString(R.string.pin_sbloccato))
        },
        consentiRimozioneConPin = {
            archivio.rimozioneConPin = true
            ServizioControllo.avvia(this, subito = true)
            ricalcola()
        },
        disinstalla = {
            // Da device owner: prima si lascia il ruolo, poi si toglie l'amministratore (ADR-0039).
            Proprietario.lascia(this)
            if (Telefono.adminAttivo(this)) {
                getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(Telefono.amministratore(this))
            }
            apri(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
        },
    )
}
