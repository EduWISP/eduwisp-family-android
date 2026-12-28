// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.eduwisp.family.Archivio
import org.eduwisp.family.R
import org.eduwisp.family.Telefono
import org.eduwisp.family.api.Esito

/**
 * «Chiedi aiuto» (ADR-0043): sempre raggiungibile, anche in pausa, di notte e a tempo finito.
 * La richiesta va solo ai familiari; i numeri di aiuto si chiamano anche con le chiamate limitate.
 */
class AiutoActivity : ComponentActivity() {
    private val archivio by lazy { Archivio(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Tema {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) { Aiuto() }
            }
        }
    }

    private enum class Scelta { NESSUNA, PERICOLO, BULLISMO, PARLARE }

    @Composable
    private fun Aiuto() {
        var scelta by rememberSaveable { mutableStateOf(Scelta.NESSUNA) }
        var inviata by rememberSaveable { mutableStateOf(false) }
        var errore by rememberSaveable { mutableStateOf<String?>(null) }
        var inCorso by rememberSaveable { mutableStateOf(false) }
        val ambito = rememberCoroutineScope()

        fun invia(tipo: String, testo: String = "", luogo: String = "", daQuando: String = "", posizione: Location? = null) {
            inCorso = true
            errore = null
            ambito.launch {
                val esito = withContext(Dispatchers.IO) { archivio.api().chiediAiuto(tipo, testo, luogo, daQuando, posizione) }
                inCorso = false
                when (esito) {
                    is Esito.Ok -> inviata = true
                    is Esito.Errore -> errore = esito.messaggio
                    is Esito.Rete -> errore = getString(R.string.aiuto_senza_rete)
                }
            }
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.aiuto_titolo), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            if (inviata) {
                Text(stringResource(R.string.aiuto_inviato), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                Button(onClick = ::finish, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.aiuto_chiudi)) }
                return@Column
            }
            when (scelta) {
                Scelta.NESSUNA -> {
                    Voce(R.string.aiuto_pericolo, errore = true) { scelta = Scelta.PERICOLO }
                    Voce(R.string.aiuto_bullismo) { scelta = Scelta.BULLISMO }
                    Voce(R.string.aiuto_parlare) { scelta = Scelta.PARLARE }
                }
                Scelta.PERICOLO -> Pericolo(inCorso) { conPosizione ->
                    invia("danger", posizione = if (conPosizione) ultimaPosizione() else null)
                }
                Scelta.BULLISMO -> Bullismo(inCorso) { testo, luogo, daQuando -> invia("bullying", testo, luogo, daQuando) }
                Scelta.PARLARE -> Parlare()
            }
            errore?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (scelta != Scelta.NESSUNA) {
                OutlinedButton(onClick = { scelta = Scelta.NESSUNA; errore = null }, enabled = !inCorso, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.aiuto_indietro))
                }
            } else {
                OutlinedButton(onClick = ::finish, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.annulla)) }
            }
        }
    }

    @Composable
    private fun Voce(testo: Int, errore: Boolean = false, azione: () -> Unit) {
        Button(
            onClick = azione,
            colors = if (errore) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
            modifier = Modifier.fillMaxWidth().height(72.dp),
        ) { Text(stringResource(testo), style = MaterialTheme.typography.titleMedium) }
    }

    @Composable
    private fun Pericolo(inCorso: Boolean, avvisa: (Boolean) -> Unit) {
        var conPosizione by rememberSaveable { mutableStateOf(true) }
        val puoPosizione = archivio.regole.posizione && Telefono.posizionePermessa(this)
        Text(stringResource(R.string.aiuto_pericolo_spiega), style = MaterialTheme.typography.bodyLarge)
        if (Telefono.telefona(this)) {
            Button(
                onClick = { chiama("112") },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth().height(64.dp),
            ) { Text(stringResource(R.string.aiuto_chiama_112)) }
        }
        if (puoPosizione) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = conPosizione, onCheckedChange = { conPosizione = it })
                Text(stringResource(R.string.aiuto_con_posizione))
            }
        }
        Button(onClick = { avvisa(puoPosizione && conPosizione) }, enabled = !inCorso, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text(stringResource(R.string.aiuto_avvisa_genitori))
        }
    }

    @Composable
    private fun Bullismo(inCorso: Boolean, invia: (String, String, String) -> Unit) {
        var testo by rememberSaveable { mutableStateOf("") }
        var luogo by rememberSaveable { mutableStateOf("") }
        var daQuando by rememberSaveable { mutableStateOf("") }
        Text(stringResource(R.string.aiuto_bullismo_spiega), style = MaterialTheme.typography.bodyLarge)
        OutlinedTextField(
            value = testo,
            onValueChange = { testo = it.take(2000) },
            label = { Text(stringResource(R.string.aiuto_cosa)) },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.aiuto_dove))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((k, s) in listOf("scuola" to R.string.luogo_scuola, "online" to R.string.luogo_online, "fuori" to R.string.luogo_fuori)) {
                FilterChip(selected = luogo == k, onClick = { luogo = if (luogo == k) "" else k }, label = { Text(stringResource(s)) })
            }
        }
        OutlinedTextField(
            value = daQuando,
            onValueChange = { daQuando = it.take(100) },
            label = { Text(stringResource(R.string.aiuto_da_quando)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { invia(testo, luogo, daQuando) }, enabled = !inCorso, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text(stringResource(R.string.aiuto_avvisa_genitori))
        }
    }

    @Composable
    private fun Parlare() {
        Text(stringResource(R.string.aiuto_parlare_spiega), style = MaterialTheme.typography.bodyLarge)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.aiuto_telefono_azzurro), fontWeight = FontWeight.SemiBold)
                if (Telefono.telefona(this@AiutoActivity)) Button(onClick = { chiama("19696") }) { Text(stringResource(R.string.aiuto_chiama, "19696")) }
                Text(stringResource(R.string.aiuto_114), fontWeight = FontWeight.SemiBold)
                if (Telefono.telefona(this@AiutoActivity)) Button(onClick = { chiama("114") }) { Text(stringResource(R.string.aiuto_chiama, "114")) }
            }
        }
        Text(stringResource(R.string.aiuto_parlare_nessuno), style = MaterialTheme.typography.bodySmall)
    }

    /** Apre la tastiera con il numero: è il figlio a premere «chiama». */
    private fun chiama(numero: String) {
        val tentativi = buildList {
            if (numero == "112") add(Intent(Telefono.TASTIERA_EMERGENZA))
            add(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$numero")))
        }
        for (i in tentativi) {
            try {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: SecurityException) {
                continue
            }
        }
    }

    /** La posizione più recente che il telefono conosce, solo se il figlio l'ha scelta. */
    @SuppressLint("MissingPermission")
    private fun ultimaPosizione(): Location? = try {
        val lm = getSystemService(LocationManager::class.java)
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { it in lm.allProviders }
            .mapNotNull { lm.getLastKnownLocation(it) }
            .maxByOrNull { it.time }
    } catch (e: SecurityException) {
        null
    }
}
