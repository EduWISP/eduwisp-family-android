// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.text.format.DateUtils
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.eduwisp.family.BuildConfig
import org.eduwisp.family.R
import org.eduwisp.family.Telefono
import org.eduwisp.family.regole.CollegaQr
import org.eduwisp.family.regole.Decisore
import org.eduwisp.family.regole.Pin
import org.eduwisp.family.regole.Regole
import java.time.Instant
import java.time.LocalTime

/** Azioni delle schermate, eseguite da MainActivity. */
class Azioni(
    val collega: (server: String, codice: String) -> Unit,
    val inquadra: () -> Unit,
    val nuovoPin: (String) -> Unit,
    val chiediPermesso: (Permesso) -> Unit,
    val impostazioniApp: () -> Unit,
    val fineConfigurazione: () -> Unit,
    val aggiorna: () -> Unit,
    val tempoExtra: (minuti: Int, nota: String) -> Unit,
    val chiediRimozione: () -> Unit,
    val consensoPosizione: (Boolean) -> Unit,
    val verificaPin: (String) -> Boolean,
    val attesaPin: () -> Long,
    val pinCorto: () -> Boolean,
    val sbloccaImpostazioni: () -> Unit,
    val consentiRimozioneConPin: () -> Unit,
    val disinstalla: () -> Unit,
)

/** Permessi che servono con queste regole; la batteria si chiede solo se l'app viene fermata. */
fun richiesti(r: Regole): List<Permesso> = buildList {
    add(Permesso.NOTIFICHE)
    // Per prima: con il servizio attivo l'app può tornare da sola in primo piano dopo gli altri.
    add(Permesso.ACCESSIBILITA)
    if (r.posizione) {
        add(Permesso.POSIZIONE)
        add(Permesso.POSIZIONE_SEMPRE)
    }
    if (r.protetta) add(Permesso.AMMINISTRATORE)
    if (r.bloccaChiamate) add(Permesso.CHIAMATE)
    if (r.filtroWeb.attivo) add(Permesso.FILTRO_WEB)
}

/** Minuti per difetto; [perEccesso] per il tempo che resta (mai «59» quando non si è usato nulla). */
fun durata(secondi: Long, perEccesso: Boolean = false): String {
    val min = if (perEccesso) (secondi + 59) / 60 else secondi / 60
    return when {
        min >= 60 && min % 60 == 0L -> "${min / 60} h"
        min >= 60 -> "${min / 60} h ${min % 60} min"
        else -> "$min min"
    }
}

private val verde = Color(0xFF0F766E)

@Composable
fun FamilyApp(stato: Stato, attesa: Boolean, azioni: Azioni) {
    // Android 15 disegna sotto le barre di sistema: si lascia lo spazio.
    val modo = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp)
    // Filtro web acceso dal genitore dopo la configurazione: il permesso VPN si chiede come
    // un passo vero, non solo come scheda da riattivare (ADR-0042). «Più tardi» vale fino alla
    // prossima apertura dell'app; il genitore riceve comunque l'avviso del filtro spento.
    var rinviato by rememberSaveable { mutableStateOf(false) }
    val nuovoFiltro = stato.configurato && !rinviato && Permesso.FILTRO_WEB in richiesti(stato.regole) &&
        stato.permessi[Permesso.FILTRO_WEB] != true
    when {
        !stato.collegato -> Collega(stato.server, attesa, azioni, modo)
        stato.regole.protetta && !stato.haPin -> NuovoPin(stato.regole, azioni.nuovoPin, modo)
        !stato.configurato -> Configurazione(stato, azioni, modo)
        nuovoFiltro -> NuovoPasso(Permesso.FILTRO_WEB, azioni, { rinviato = true }, modo)
        else -> Principale(stato, attesa, azioni, modo)
    }
}

/** Una protezione aggiunta dopo la configurazione: perché, come attivarla, «Più tardi». */
@Composable
private fun NuovoPasso(p: Permesso, azioni: Azioni, dopo: () -> Unit, modo: Modifier) {
    val i = info(p)
    LazyColumn(modo, verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Spacer(Modifier.height(8.dp)) }
        item { Text(stringResource(R.string.nuova_protezione), style = MaterialTheme.typography.labelLarge) }
        item { IconaGrande(i.icona) }
        item { Titolo(stringResource(i.titolo), centrato = true) }
        item { Text(stringResource(i.perche), style = MaterialTheme.typography.bodyLarge) }
        item {
            Scheda(colore = MaterialTheme.colorScheme.secondaryContainer) {
                Riga(Icons.Default.Info, stringResource(i.come), MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        item { BottoneGrande(stringResource(R.string.attiva)) { azioni.chiediPermesso(p) } }
        item { TextButton(onClick = dopo) { Text(stringResource(R.string.piu_tardi)) } }
    }
}

@Composable
private fun IconaGrande(icona: ImageVector, colore: Color = MaterialTheme.colorScheme.primary) =
    Icon(icona, contentDescription = null, tint = colore, modifier = Modifier.size(56.dp))

@Composable
private fun Titolo(testo: String, centrato: Boolean = false) = Text(
    testo,
    style = MaterialTheme.typography.headlineSmall,
    fontWeight = FontWeight.SemiBold,
    textAlign = if (centrato) TextAlign.Center else null,
    modifier = if (centrato) Modifier.fillMaxWidth() else Modifier,
)

@Composable
private fun Scheda(
    titolo: String? = null,
    colore: Color = MaterialTheme.colorScheme.surfaceVariant,
    contenuto: @Composable () -> Unit,
) = Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = colore)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        titolo?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        contenuto()
    }
}

@Composable
private fun Riga(icona: ImageVector, testo: String, colore: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icona, contentDescription = null, tint = colore, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(testo, style = MaterialTheme.typography.bodyLarge)
    }

@Composable
private fun BottoneGrande(testo: String, abilitato: Boolean = true, azione: () -> Unit) =
    Button(onClick = azione, enabled = abilitato, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(testo, style = MaterialTheme.typography.titleMedium)
    }

// --- Collegamento ---------------------------------------------------------------

@Composable
private fun Collega(serverIniziale: String, attesa: Boolean, azioni: Azioni, modo: Modifier) {
    var server by rememberSaveable { mutableStateOf(serverIniziale) }
    var codice by rememberSaveable { mutableStateOf("") }
    var avanzate by rememberSaveable { mutableStateOf(false) }
    val errore = ErroreCollega.testo
    // Dopo un errore si vede subito il server usato, per correggerlo.
    LaunchedEffect(errore) { if (errore != null) avanzate = true }
    val sicuro = CollegaQr.serverSicuro(server, BuildConfig.DEBUG)
    LazyColumn(modo, verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Spacer(Modifier.height(8.dp)) }
        item { IconaGrande(Icons.Default.Phone) }
        item { Titolo(stringResource(R.string.collega_titolo), centrato = true) }
        item {
            Scheda {
                Riga(Icons.Default.LocationOn, stringResource(R.string.collega_punto_posizione))
                Riga(Icons.Default.DateRange, stringResource(R.string.collega_punto_tempo))
                Riga(Icons.Default.Notifications, stringResource(R.string.collega_punto_visibile))
                Riga(Icons.Default.Lock, stringResource(R.string.collega_punto_privato))
            }
        }
        item { Text(stringResource(R.string.collega_istruzioni), style = MaterialTheme.typography.bodyLarge) }
        item { BottoneGrande(stringResource(R.string.qr_bottone), !attesa, azioni.inquadra) }
        item { Text(stringResource(R.string.qr_oppure)) }
        item {
            OutlinedTextField(
                value = codice,
                onValueChange = { v -> codice = v.uppercase().filter { it.isLetterOrDigit() }.take(10) },
                label = { Text(stringResource(R.string.codice)) },
                placeholder = { Text("ABCD123456") },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace, letterSpacing = 3.sp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (errore != null) {
            item { Text(errore, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge) }
        }
        item {
            BottoneGrande(
                stringResource(if (attesa) R.string.attendi else R.string.collega),
                abilitato = !attesa && codice.length == 10 && sicuro,
            ) { azioni.collega(server, codice) }
        }
        item {
            TextButton(onClick = { avanzate = !avanzate }) { Text(stringResource(R.string.opzioni_avanzate)) }
            if (avanzate) {
                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it.trim() },
                    label = { Text(stringResource(R.string.server)) },
                    supportingText = { Text(stringResource(R.string.server_aiuto)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item { Piede() }
    }
}

@Composable
private fun NuovoPin(regole: Regole, salva: (String) -> Unit, modo: Modifier) {
    var pin by rememberSaveable { mutableStateOf("") }
    var ripeti by rememberSaveable { mutableStateOf("") }
    LazyColumn(modo, verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Spacer(Modifier.height(8.dp)) }
        item { Passo(1, richiesti(regole).size + 2) } // PIN, permessi, «pronto»
        item { IconaGrande(Icons.Default.Lock) }
        item { Titolo(stringResource(R.string.pin_nuovo_titolo), centrato = true) }
        item { Text(stringResource(R.string.pin_nuovo_spiegazione, regole.figlio), style = MaterialTheme.typography.bodyLarge) }
        item { CampoPin(pin, { pin = it }, stringResource(R.string.pin_nuovo)) }
        item { CampoPin(ripeti, { ripeti = it }, stringResource(R.string.pin_ripeti)) }
        if (ripeti.length >= Pin.MIN && ripeti != pin) {
            item { Text(stringResource(R.string.pin_diversi), color = MaterialTheme.colorScheme.error) }
        }
        if (Pin.valido(pin) && Pin.banale(pin)) {
            item { Text(stringResource(R.string.pin_banale), color = MaterialTheme.colorScheme.error) }
        }
        item { BottoneGrande(stringResource(R.string.avanti), Pin.valido(pin) && !Pin.banale(pin) && pin == ripeti) { salva(pin) } }
    }
}

// --- Configurazione guidata -----------------------------------------------------

@Composable
private fun Passo(n: Int, di: Int) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(R.string.passo_di, n, di), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    LinearProgressIndicator(progress = { n.toFloat() / di }, modifier = Modifier.fillMaxWidth())
}

private class InfoPermesso(val icona: ImageVector, val titolo: Int, val perche: Int, val come: Int)

private fun info(p: Permesso) = when (p) {
    Permesso.NOTIFICHE -> InfoPermesso(Icons.Default.Notifications, R.string.perm_notifiche, R.string.perm_notifiche_perche, R.string.perm_notifiche_come)
    Permesso.POSIZIONE -> InfoPermesso(Icons.Default.LocationOn, R.string.perm_posizione, R.string.perm_posizione_perche, R.string.perm_posizione_come)
    Permesso.POSIZIONE_SEMPRE -> InfoPermesso(Icons.Default.LocationOn, R.string.perm_posizione_sempre, R.string.perm_posizione_sempre_perche, R.string.perm_posizione_sempre_come)
    Permesso.ACCESSIBILITA -> InfoPermesso(Icons.Default.Face, R.string.perm_accessibilita, R.string.perm_accessibilita_perche, R.string.perm_accessibilita_come)
    Permesso.AMMINISTRATORE -> InfoPermesso(Icons.Default.Lock, R.string.perm_admin, R.string.perm_admin_perche, R.string.perm_admin_come)
    Permesso.BATTERIA -> InfoPermesso(Icons.Default.Settings, R.string.perm_batteria, R.string.perm_batteria_perche, R.string.perm_batteria_come)
    Permesso.CHIAMATE -> InfoPermesso(Icons.Default.Phone, R.string.perm_chiamate, R.string.perm_chiamate_perche, R.string.perm_chiamate_come)
    Permesso.FILTRO_WEB -> InfoPermesso(Icons.Default.Lock, R.string.perm_filtro, R.string.perm_filtro_perche, R.string.perm_filtro_come)
}

/** Un permesso alla volta, con il perché e cosa toccare; si va avanti da soli quando è attivo. */
@Composable
private fun Configurazione(stato: Stato, azioni: Azioni, modo: Modifier) {
    val passi = richiesti(stato.regole)
    val prossimo = passi.firstOrNull { stato.permessi[it] != true }
    // Con il PIN già scelto dal genitore nella sua app c'è un passo in meno; l'ultimo è «tutto pronto».
    val primo = if (stato.regole.protetta && !stato.pinDelGenitore) 2 else 1
    val totale = passi.size + primo
    LazyColumn(modo, verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Spacer(Modifier.height(8.dp)) }
        if (prossimo == null) {
            item { Passo(totale, totale) }
            item { IconaGrande(Icons.Default.CheckCircle, verde) }
            item { Titolo(stringResource(R.string.pronto_titolo), centrato = true) }
            item { Text(stringResource(R.string.pronto_spiegazione, stato.regole.figlio), style = MaterialTheme.typography.bodyLarge) }
            item { BottoneGrande(stringResource(R.string.inizia), azione = azioni.fineConfigurazione) }
        } else {
            val i = info(prossimo)
            item { Passo(primo + passi.indexOf(prossimo), totale) }
            item { IconaGrande(i.icona) }
            item { Titolo(stringResource(i.titolo), centrato = true) }
            item { Text(stringResource(i.perche), style = MaterialTheme.typography.bodyLarge) }
            item {
                Scheda(colore = MaterialTheme.colorScheme.secondaryContainer) {
                    Riga(Icons.Default.Info, stringResource(i.come), MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            item { BottoneGrande(stringResource(R.string.attiva)) { azioni.chiediPermesso(prossimo) } }
            if (prossimo == Permesso.ACCESSIBILITA) {
                item {
                    Text(stringResource(R.string.impostazioni_limitate), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = azioni.impostazioniApp) { Text(stringResource(R.string.apri_info_app)) }
                }
            }
        }
    }
}

// --- Schermata del figlio -------------------------------------------------------

@Composable
private fun Principale(stato: Stato, attesa: Boolean, azioni: Azioni, modo: Modifier) {
    val r = stato.regole
    val ctx = LocalContext.current
    var extra by rememberSaveable { mutableStateOf(false) }
    var areaGenitore by rememberSaveable { mutableStateOf(false) }
    var dettagli by rememberSaveable { mutableStateOf(false) }
    val mancanti = richiesti(r).filter { stato.permessi[it] != true }
    val adesso = Instant.now()
    val pausa = r.pausaFino?.takeIf { it.isAfter(adesso) }
    val notte = Decisore.inNotte(r, LocalTime.now())
    val chi = r.familiari.joinToString(", ").ifBlank { stringResource(R.string.i_tuoi_familiari) }

    LazyColumn(modo, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Titolo(stringResource(R.string.ciao, r.figlio))
                Spacer(Modifier.weight(1f))
                IconButton(onClick = azioni.aggiorna, enabled = !attesa) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.aggiorna))
                }
            }
        }
        item {
            OutlinedButton(
                onClick = { ctx.startActivity(android.content.Intent(ctx, AiutoActivity::class.java)) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(stringResource(R.string.aiuto_titolo)) }
        }
        // Stato in una riga: tutto a posto, oppure cosa manca.
        item {
            if (mancanti.isEmpty()) {
                Scheda(colore = Color(0xFFDCFCE7)) {
                    Riga(Icons.Default.CheckCircle, stringResource(R.string.tutto_a_posto), verde)
                }
            } else {
                Scheda(colore = MaterialTheme.colorScheme.errorContainer) {
                    Riga(Icons.Default.Warning, stringResource(R.string.protezioni_mancanti), MaterialTheme.colorScheme.error)
                    for (p in mancanti) {
                        OutlinedButton(onClick = { azioni.chiediPermesso(p) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.riattiva, stringResource(info(p).titolo)))
                        }
                    }
                }
            }
        }
        if (stato.batteriaConsigliata) {
            item {
                Scheda(stringResource(R.string.perm_batteria)) {
                    Text(stringResource(R.string.batteria_serve))
                    OutlinedButton(onClick = { azioni.chiediPermesso(Permesso.BATTERIA) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.attiva))
                    }
                }
            }
        }
        if (pausa != null || notte) {
            item {
                Scheda(colore = MaterialTheme.colorScheme.tertiaryContainer) {
                    if (pausa != null) {
                        val ora = DateUtils.formatDateTime(ctx, pausa.toEpochMilli(), DateUtils.FORMAT_SHOW_TIME)
                        Riga(Icons.Default.Lock, stringResource(R.string.ora_pausa, ora))
                    } else {
                        Riga(Icons.Default.Star, stringResource(R.string.ora_notte, r.notteFino.toString()))
                    }
                }
            }
        }
        item {
            Scheda(stringResource(R.string.oggi)) {
                // La barra segue il limite complessivo; senza, quello di questo dispositivo.
                val limite = r.limiteGiornaliero ?: r.limiteDispositivo
                if (limite != null) {
                    val totale = (limite + r.tempoExtraOggi) * 60L
                    Text(
                        stringResource(R.string.ti_restano, durata(stato.rimanenti ?: 0, perEccesso = true)),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = if ((stato.rimanenti ?: 0) < 15 * 60) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                    LinearProgressIndicator(
                        progress = { (stato.usoTotale.toFloat() / totale.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                    )
                    Text(stringResource(R.string.usato_di, durata(stato.usoTotale), durata(totale)))
                    if (r.tempoExtraOggi > 0) Text(stringResource(R.string.extra_oggi, r.tempoExtraOggi), color = verde)
                } else {
                    Text(
                        durata(stato.usoTotale),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(stringResource(R.string.usato_senza_limite))
                }
                if (stato.usoAltrove >= 60) Text(stringResource(R.string.usato_altrove, durata(stato.usoAltrove)))
                for ((p, extra) in r.tempoExtraApp) {
                    Text(stringResource(R.string.extra_app_oggi, Telefono.nome(ctx, p), extra.sumOf { it.minuti }), color = verde)
                }
                val massimo = stato.usoOggi.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
                for ((nome, secondi) in stato.usoOggi.take(5)) {
                    Column {
                        Row(Modifier.fillMaxWidth()) {
                            Text(nome, Modifier.weight(1f))
                            Text(durata(secondi), fontWeight = FontWeight.SemiBold)
                        }
                        LinearProgressIndicator(
                            progress = { secondi.toFloat() / massimo },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }
        }
        item { BottoneGrande(stringResource(R.string.chiedi_tempo_extra), !attesa) { extra = true } }
        item {
            Scheda(stringResource(R.string.regole)) {
                var nessuna = true
                if (r.limiteGiornaliero != null) {
                    nessuna = false
                    Riga(Icons.Default.DateRange, stringResource(R.string.regola_limite, durata(r.limiteGiornaliero * 60L)))
                }
                if (r.limiteDispositivo != null) {
                    nessuna = false
                    Riga(Icons.Default.DateRange, stringResource(R.string.regola_limite_dispositivo, durata(r.limiteDispositivo * 60L)))
                }
                if (r.notteDalle != null && r.notteFino != null) {
                    nessuna = false
                    Riga(Icons.Default.Star, stringResource(R.string.regola_notte, r.notteDalle.toString(), r.notteFino.toString()))
                }
                if (r.soloScelte) {
                    nessuna = false
                    val scelte = (r.appScelte + r.limitiApp.keys).map { Telefono.nome(ctx, it) }.sorted()
                    Riga(Icons.Default.Lock, stringResource(R.string.regola_solo_scelte, scelte.joinToString(", ").ifBlank { "—" }))
                }
                if (r.appBloccate.isNotEmpty()) {
                    nessuna = false
                    Riga(Icons.Default.Lock, stringResource(R.string.regola_bloccate, r.appBloccate.joinToString(", ") { Telefono.nome(ctx, it) }))
                }
                for ((p, m) in r.limitiApp) {
                    nessuna = false
                    Riga(Icons.Default.DateRange, stringResource(R.string.regola_limite_app, Telefono.nome(ctx, p), durata(m * 60L)))
                }
                if (nessuna) Text(stringResource(R.string.nessuna_regola))
            }
        }
        // Solo se il genitore blocca le chiamate e il telefono può farlo davvero.
        if (r.bloccaChiamate && Telefono.statoChiamate(ctx) != Telefono.CHIAMATE_NON_SUPPORTATE) {
            item { Scheda(stringResource(R.string.chiamate)) { PuoiChiamare(r) } }
        }
        if (r.filtroWeb.attivo) {
            // Mai nascosto (ADR-0042): il figlio vede cosa è bloccato per lui.
            item {
                Scheda(stringResource(R.string.filtro_web)) {
                    val nomi = r.filtroWeb.categorie.map { org.eduwisp.family.filtro.nomeCategoria(ctx, it, r.filtroWeb.nomiCategorie[it]) }
                    Text(if (nomi.isEmpty()) stringResource(R.string.filtro_web_solo_siti) else stringResource(R.string.filtro_web_categorie, nomi.joinToString(", ")))
                    if (r.filtroWeb.ricercaSicura.isNotEmpty()) Text(stringResource(R.string.filtro_web_ricerca_sicura), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.filtro_web_chiedi), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Scheda(stringResource(R.string.chi_vede)) {
                Riga(
                    Icons.Default.LocationOn,
                    stringResource(if (r.posizione) R.string.vedono_con_posizione else R.string.vedono_senza_posizione, chi),
                )
                TextButton(onClick = { dettagli = !dettagli }) {
                    Text(stringResource(if (dettagli) R.string.meno_dettagli else R.string.cosa_vedono))
                }
                if (dettagli) {
                    Text(stringResource(R.string.vedono_elenco))
                    if (r.luoghi.isNotEmpty()) Text(stringResource(R.string.vedono_luoghi, r.luoghi.joinToString(", ")))
                    Text(stringResource(R.string.non_vedono))
                }
            }
        }
        if (r.maggiorenne) {
            item {
                Scheda(stringResource(R.string.maggiorenne_titolo)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.consenso_posizione), Modifier.weight(1f))
                        Switch(checked = r.consensoPosizione == true, onCheckedChange = azioni.consensoPosizione, enabled = !attesa)
                    }
                    Text(stringResource(R.string.maggiorenne_spiegazione), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Scheda(stringResource(R.string.altro)) {
                if (r.rimozioneConsentita || stato.rimozioneConPin) {
                    Text(stringResource(R.string.rimozione_consentita))
                    OutlinedButton(onClick = azioni.disinstalla, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.disinstalla)) }
                } else {
                    OutlinedButton(onClick = azioni.chiediRimozione, enabled = !attesa, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.chiedi_rimozione))
                    }
                }
                if (stato.haPin) {
                    OutlinedButton(onClick = { areaGenitore = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.area_genitore))
                    }
                }
            }
        }
        item {
            val contatto = if (stato.ultimoContatto > 0) {
                DateUtils.getRelativeTimeSpanString(stato.ultimoContatto).toString()
            } else {
                stringResource(R.string.mai)
            }
            Text(stringResource(R.string.ultimo_contatto, contatto), style = MaterialTheme.typography.bodySmall)
            Piede()
        }
    }
    if (extra) TempoExtra({ extra = false }) { m, n -> extra = false; azioni.tempoExtra(m, n) }
    if (areaGenitore) AreaGenitore(azioni, stato.pinDelGenitore) { areaGenitore = false }
}

@Composable
private fun TempoExtra(chiudi: () -> Unit, invia: (Int, String) -> Unit) {
    var nota by rememberSaveable { mutableStateOf("") }
    var minuti by rememberSaveable { mutableStateOf(30) }
    AlertDialog(
        onDismissRequest = chiudi,
        icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
        title = { Text(stringResource(R.string.chiedi_tempo_extra)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.extra_quanto))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in listOf(15, 30, 60)) {
                        FilterChip(selected = minuti == m, onClick = { minuti = m }, label = { Text(stringResource(R.string.minuti, m)) })
                    }
                }
                OutlinedTextField(nota, { nota = it.take(200) }, label = { Text(stringResource(R.string.extra_nota)) })
            }
        },
        confirmButton = { Button(onClick = { invia(minuti, nota) }) { Text(stringResource(R.string.invia)) } },
        dismissButton = { TextButton(onClick = chiudi) { Text(stringResource(R.string.annulla)) } },
    )
}

@Composable
private fun AreaGenitore(azioni: Azioni, pinDelGenitore: Boolean, chiudi: () -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    var aperta by rememberSaveable { mutableStateOf(false) }
    var errore by rememberSaveable { mutableStateOf(false) }
    var nuovo by rememberSaveable { mutableStateOf("") }
    var verifica by remember { mutableStateOf(false) }
    val ambito = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = chiudi,
        icon = { Icon(Icons.Default.Lock, contentDescription = null) },
        title = { Text(stringResource(R.string.area_genitore)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!aperta) {
                    Text(stringResource(R.string.area_genitore_spiegazione))
                    CampoPin(pin, { pin = it; errore = false }, stringResource(R.string.pin_familiare))
                    if (errore) {
                        val attesa = azioni.attesaPin()
                        Text(
                            if (attesa > 0) stringResource(R.string.pin_attendi, (attesa / 1000).toInt() + 1) else stringResource(R.string.pin_sbagliato),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    OutlinedButton(onClick = { azioni.sbloccaImpostazioni(); chiudi() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.sblocca_impostazioni))
                    }
                    OutlinedButton(onClick = { azioni.consentiRimozioneConPin(); chiudi() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.consenti_rimozione))
                    }
                    if (pinDelGenitore) {
                        Text(stringResource(R.string.pin_dalla_tua_app))
                        return@Column
                    }
                    Box(Modifier.height(4.dp))
                    if (azioni.pinCorto()) Text(stringResource(R.string.pin_corto), color = MaterialTheme.colorScheme.error)
                    CampoPin(nuovo, { nuovo = it }, stringResource(R.string.pin_nuovo))
                    if (Pin.valido(nuovo) && Pin.banale(nuovo)) Text(stringResource(R.string.pin_banale), color = MaterialTheme.colorScheme.error)
                    OutlinedButton(
                        onClick = { azioni.nuovoPin(nuovo); chiudi() },
                        enabled = Pin.valido(nuovo) && !Pin.banale(nuovo),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.cambia_pin)) }
                }
            }
        },
        confirmButton = {
            if (!aperta) {
                Button(onClick = {
                    verifica = true
                    ambito.launch {
                        val ok = withContext(Dispatchers.Default) { azioni.verificaPin(pin) }
                        verifica = false
                        if (ok) aperta = true else {
                            errore = true
                            pin = ""
                        }
                    }
                }, enabled = pin.length >= 4 && !verifica) { Text(stringResource(R.string.conferma)) }
            }
        },
        dismissButton = { TextButton(onClick = chiudi) { Text(stringResource(R.string.chiudi)) } },
    )
}

@Composable
fun Piede() = Text(
    stringResource(R.string.basato_su, BuildConfig.VERSION_NAME),
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.outline,
)

/** Chi si può sempre chiamare: il tocco apre la tastiera con il numero, non chiama da solo. */
@Composable
fun PuoiChiamare(r: Regole) {
    val ctx = LocalContext.current
    Text(stringResource(R.string.puoi_chiamare))
    for (c in r.numeriConsentiti) {
        OutlinedButton(onClick = {
            try {
                ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", c.numero, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) {
                Log.i("EduWispFamily", "nessuna tastiera")
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(c.nome) }
    }
    Text(stringResource(R.string.sempre_possibile), style = MaterialTheme.typography.bodySmall)
}

/** Ultimo errore del collegamento, mostrato sulla schermata finché non si riprova. */
object ErroreCollega {
    var testo by mutableStateOf<String?>(null)
}
