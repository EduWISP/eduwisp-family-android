// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.ui

import android.content.Context
import org.eduwisp.family.Telefono
import android.net.Uri
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import android.text.format.DateUtils
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.eduwisp.family.Archivio
import org.eduwisp.family.R
import org.eduwisp.family.api.Esito
import org.eduwisp.family.regole.Motivo

/**
 * Si apre sopra le altre app: spiega al figlio perché un'app è bloccata, oppure chiede il PIN
 * del familiare prima di una schermata da cui si potrebbe togliere il controllo.
 */
class BloccoActivity : ComponentActivity() {
    private val archivio by lazy { Archivio(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = casa()
        })
        mostra(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        mostra(intent)
    }

    private fun mostra(intent: Intent) {
        val motivo = intent.getStringExtra(MOTIVO)?.let { runCatching { Motivo.valueOf(it) }.getOrNull() }
        val app = intent.getStringExtra(APP).orEmpty()
        val pacchetto = intent.getStringExtra(PACCHETTO).orEmpty()
        setContent {
            Tema {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if (motivo == null) Pin() else Blocco(motivo, app, pacchetto)
                }
            }
        }
    }

    private fun casa() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    @Composable
    private fun Blocco(motivo: Motivo, app: String, pacchetto: String) {
        val ambito = rememberCoroutineScope()
        var inviata by remember { mutableStateOf(false) }
        var minuti by remember { mutableStateOf(30) }
        var soloApp by remember { mutableStateOf(true) }
        val r = archivio.regole
        val (icona, titolo, dettaglio) = when (motivo) {
            Motivo.PAUSA -> Triple(
                Icons.Default.Lock,
                stringResource(R.string.blocco_pausa_titolo),
                stringResource(
                    R.string.blocco_pausa,
                    r.pausaFino?.let { DateUtils.formatDateTime(this, it.toEpochMilli(), DateUtils.FORMAT_SHOW_TIME) } ?: "",
                ),
            )
            Motivo.NOTTE -> Triple(Icons.Default.Star, stringResource(R.string.blocco_notte_titolo), stringResource(R.string.blocco_notte, r.notteFino?.toString() ?: ""))
            Motivo.BLOCCATA -> Triple(Icons.Default.Lock, stringResource(R.string.blocco_app_titolo), stringResource(R.string.blocco_app, app))
            Motivo.NUOVA -> Triple(Icons.Default.Lock, stringResource(R.string.blocco_nuova_titolo), stringResource(R.string.blocco_nuova, app))
            Motivo.CHIAMATA -> Triple(Icons.Default.Phone, stringResource(R.string.blocco_chiamata_titolo), stringResource(R.string.blocco_chiamata))
            Motivo.LIMITE_APP -> Triple(Icons.Default.DateRange, stringResource(R.string.blocco_limite_titolo), stringResource(R.string.blocco_limite_app, app))
            Motivo.LIMITE_GIORNALIERO -> Triple(Icons.Default.DateRange, stringResource(R.string.blocco_limite_titolo), stringResource(R.string.blocco_limite))
            Motivo.LIMITE_DISPOSITIVO -> Triple(Icons.Default.DateRange, stringResource(R.string.blocco_limite_titolo), stringResource(R.string.blocco_limite_dispositivo))
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icona, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(72.dp))
            Text(titolo, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(dettaglio, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if (motivo == Motivo.LIMITE_APP || motivo == Motivo.LIMITE_GIORNALIERO || motivo == Motivo.LIMITE_DISPOSITIVO || motivo == Motivo.BLOCCATA) {
                if (inviata) {
                    Text(stringResource(R.string.extra_inviata), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.primary)
                } else {
                    Text(stringResource(R.string.extra_chiedi), textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (m in listOf(15, 30, 60)) {
                            FilterChip(selected = minuti == m, onClick = { minuti = m }, label = { Text(stringResource(R.string.minuti, m)) })
                        }
                    }
                    // Finito il limite dell'app serve tempo per quell'app; altrimenti sceglie il figlio.
                    if (motivo != Motivo.LIMITE_APP && motivo != Motivo.BLOCCATA) {
                        FilterChip(selected = soloApp, onClick = { soloApp = true }, label = { Text(stringResource(R.string.extra_solo_app, app)) })
                        FilterChip(selected = !soloApp, onClick = { soloApp = false }, label = { Text(stringResource(R.string.extra_tutto)) })
                    }
                    OutlinedButton(onClick = {
                        ambito.launch {
                            val esito = withContext(Dispatchers.IO) { if (soloApp) archivio.api().tempoExtra(minuti, "", pacchetto, app) else archivio.api().tempoExtra(minuti, "") }
                            when (esito) {
                                is Esito.Ok -> inviata = true
                                is Esito.Errore -> avviso(esito.messaggio)
                                is Esito.Rete -> avviso(getString(R.string.errore_rete))
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.chiedi_tempo_extra)) }
                }
            }
            if (motivo == Motivo.CHIAMATA) PuoiChiamare(r)
            Button(onClick = ::casa, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.torna_home)) }
            if (motivo.tutto || motivo == Motivo.CHIAMATA) Emergenza()
            OutlinedButton(
                onClick = { startActivity(Intent(this@BloccoActivity, AiutoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.aiuto_titolo)) }
        }
    }

    /** Sempre a portata di mano, anche in pausa o di notte: apre la tastiera, non chiama da sola. */
    @Composable
    private fun Emergenza() {
        if (!Telefono.telefona(this)) return
        OutlinedButton(onClick = {
            for (i in listOf(Intent(Telefono.TASTIERA_EMERGENZA), Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")))) {
                try {
                    startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    break
                } catch (e: ActivityNotFoundException) {
                    continue
                } catch (e: SecurityException) {
                    continue
                }
            }
        }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text(stringResource(R.string.chiamata_emergenza), color = MaterialTheme.colorScheme.error)
        }
    }

    @Composable
    private fun Pin() {
        var pin by remember { mutableStateOf("") }
        var errore by remember { mutableStateOf(false) }
        var verifica by remember { mutableStateOf(false) }
        val ambito = rememberCoroutineScope()
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(72.dp))
            Text(stringResource(R.string.pin_titolo), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.pin_spiegazione), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            CampoPin(pin, { pin = it; errore = false }, stringResource(R.string.pin_familiare))
            if (errore) {
                val attesa = archivio.attesaPinMs()
                Text(
                    if (attesa > 0) stringResource(R.string.pin_attendi, (attesa / 1000).toInt() + 1) else stringResource(R.string.pin_sbagliato),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(onClick = {
                verifica = true
                ambito.launch {
                    // PBKDF2 con 600.000 giri: circa un secondo, fuori dal thread dell'interfaccia.
                    val ok = withContext(Dispatchers.Default) { archivio.verificaPin(pin) }
                    verifica = false
                    if (ok) {
                        archivio.sbloccatoFino = System.currentTimeMillis() + Archivio.SBLOCCO_MS
                        avviso(getString(R.string.pin_sbloccato))
                        finish()
                    } else {
                        errore = true
                        pin = ""
                    }
                }
            }, enabled = pin.length >= 4 && !verifica, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.conferma))
            }
            OutlinedButton(onClick = ::casa, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.annulla)) }
            Emergenza()
        }
    }

    private fun avviso(testo: String) = Toast.makeText(this, testo, Toast.LENGTH_LONG).show()

    companion object {
        private const val MOTIVO = "motivo"
        private const val APP = "app"
        private const val PACCHETTO = "pacchetto"

        private fun base(ctx: Context) = Intent(ctx, BloccoActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        fun blocco(ctx: Context, motivo: Motivo, app: String, pacchetto: String): Intent =
            base(ctx).putExtra(MOTIVO, motivo.name).putExtra(APP, app).putExtra(PACCHETTO, pacchetto)

        fun pin(ctx: Context): Intent = base(ctx)
    }
}
