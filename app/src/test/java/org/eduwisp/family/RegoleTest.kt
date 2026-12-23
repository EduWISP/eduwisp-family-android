// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family

import org.eduwisp.family.api.Esito
import org.eduwisp.family.api.FamilyApi
import org.eduwisp.family.api.Posizione
import org.eduwisp.family.api.UsoApp
import org.eduwisp.family.regole.Chiamate
import org.eduwisp.family.regole.Contatto
import org.eduwisp.family.regole.Decisore
import org.eduwisp.family.regole.CollegaQr
import org.eduwisp.family.regole.Contatore
import org.eduwisp.family.regole.Motivo
import org.eduwisp.family.regole.Pin
import org.eduwisp.family.regole.Protezione
import org.eduwisp.family.regole.Regole
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.LocalTime

/** Solo dati fittizi. */
class RegoleTest {
    private val json = """
        {"versione":3,"figlio":"Luca","familiari":["madre","padre"],"limite_giornaliero":60,
         "tempo_extra_oggi":15,"notte_dalle":"22:00","notte_fino":"07:00",
         "app_bloccate":["com.example.gioco"],"limiti_app":{"com.example.video":30},
         "sempre_consentite":["com.example.scuola"],"pausa_fino":null,"posizione":true,
         "maggiorenne":false,"consenso_posizione":null,"rimozione_consentita":false}
    """.trimIndent()
    private val regole = Regole.da(JSONObject(json))
    private val mezzogiorno = LocalTime.of(12, 0)
    private val ora = Instant.parse("2026-11-29T11:00:00Z")

    @Test
    fun letturaERiscrittura() {
        assertEquals(60, regole.limiteGiornaliero)
        assertEquals(LocalTime.of(22, 0), regole.notteDalle)
        assertEquals(mapOf("com.example.video" to 30), regole.limitiApp)
        assertTrue(regole.protetta)
        assertEquals(regole, Regole.da(regole.json()))
    }

    @Test
    fun appBloccataELimiti() {
        assertEquals(Motivo.BLOCCATA, Decisore.valuta("com.example.gioco", regole, emptyMap(), mezzogiorno, ora))
        assertNull(Decisore.valuta("com.example.video", regole, mapOf("com.example.video" to 29 * 60L), mezzogiorno, ora))
        assertEquals(
            Motivo.LIMITE_APP,
            Decisore.valuta("com.example.video", regole, mapOf("com.example.video" to 30 * 60L), mezzogiorno, ora),
        )
        // 60 minuti + 15 extra per tutte le app; le sempre consentite non contano.
        val uso = mapOf("com.example.a" to 50 * 60L, "com.example.b" to 25 * 60L, "com.example.scuola" to 3600L)
        assertEquals(0L, Decisore.rimanenti(uso, regole))
        assertEquals(Motivo.LIMITE_GIORNALIERO, Decisore.valuta("com.example.c", regole, uso, mezzogiorno, ora))
        assertNull(Decisore.valuta("com.example.scuola", regole, uso, mezzogiorno, ora))
    }

    @Test
    fun notteAttraversoLaMezzanotte() {
        assertTrue(Decisore.inNotte(regole, LocalTime.of(23, 30)))
        assertTrue(Decisore.inNotte(regole, LocalTime.of(6, 59)))
        assertFalse(Decisore.inNotte(regole, LocalTime.of(7, 0)))
        val pomeriggio = regole.copy(notteDalle = LocalTime.of(14, 0), notteFino = LocalTime.of(16, 0))
        assertTrue(Decisore.inNotte(pomeriggio, LocalTime.of(15, 0)))
        assertFalse(Decisore.inNotte(pomeriggio, LocalTime.of(16, 30)))
    }

    @Test
    fun pausaETelefonoSempreDisponibile() {
        val pausa = regole.copy(pausaFino = ora.plusSeconds(600))
        assertEquals(Motivo.PAUSA, Decisore.valuta("com.example.a", pausa, emptyMap(), mezzogiorno, ora))
        assertNull(Decisore.valuta("com.example.a", pausa, emptyMap(), mezzogiorno, ora.plusSeconds(601)))
        // Chiamare e la schermata iniziale non si bloccano mai.
        assertNull(Decisore.valuta("com.android.dialer", pausa, emptyMap(), mezzogiorno, ora))
        assertNull(Decisore.valuta("com.example.home", pausa, emptyMap(), mezzogiorno, ora, setOf("com.example.home")))
    }

    @Test
    fun pausaConFusoOrario() {
        val r = Regole.da(JSONObject(json).put("pausa_fino", "2026-11-29T12:30:00+01:00"))
        assertEquals(Instant.parse("2026-11-29T11:30:00Z"), r.pausaFino)
    }

    @Test
    fun maggiorenneNonProtetto() {
        assertFalse(regole.copy(maggiorenne = true).protetta)
        assertFalse(regole.copy(rimozioneConsentita = true).protetta)
    }

    @Test
    fun soloLeAppScelte() {
        val r = Regole(soloScelte = true, appScelte = setOf("libro"), limitiApp = mapOf("video" to 30))
        assertEquals(r, Regole.da(org.json.JSONObject(r.json().toString())))
        assertNull(decidi("libro", r, emptyMap()))
        assertNull(decidi("video", r, emptyMap()))
        assertEquals(Motivo.LIMITE_APP, decidi("video", r, mapOf("video" to 1800L)))
        assertEquals(Motivo.BLOCCATA, decidi("app.nuova", r, emptyMap()))
        // Sblocco a tempo, finestre di sistema, telefono e questa app restano usabili.
        assertNull(decidi("app.nuova", r.copy(tempoExtraApp = mapOf("app.nuova" to listOf(org.eduwisp.family.regole.ExtraApp(0, 15)))), emptyMap()))
        assertNull(Decisore.valuta("sistema.condividi", r, emptyMap(), java.time.LocalTime.NOON, java.time.Instant.EPOCH, conIcona = false))
        assertNull(Decisore.valuta("com.android.contacts", r, emptyMap(), java.time.LocalTime.NOON, java.time.Instant.EPOCH, setOf("com.android.contacts")))
        assertNull(decidi("org.eduwisp.family", r, emptyMap()))
    }

    @Test
    fun appNuoveDaApprovare() {
        val r = Regole(appApprovate = setOf("libro", "com.google.x"))
        assertEquals(r, Regole.da(org.json.JSONObject(r.json().toString())))
        assertNull(decidi("libro", r, emptyMap()))
        assertEquals(Motivo.NUOVA, decidi("gioco", r, emptyMap()))
        assertNull(decidi("gioco", Regole(), emptyMap())) // approvazione spenta o elenco non ancora inviato
        assertNull(decidi("org.eduwisp.family", r, emptyMap()))
        assertNull(Decisore.valuta("sistema", r, emptyMap(), java.time.LocalTime.NOON, java.time.Instant.EPOCH, conIcona = false))
        assertNull(Decisore.valuta("com.android.contacts", r, emptyMap(), java.time.LocalTime.NOON, java.time.Instant.EPOCH, setOf("com.android.contacts")))
    }

    @Test
    fun tempoContatoDalServizio() {
        val oggi = java.time.LocalDate.of(2026, 12, 2)
        val c = Contatore(oggi, mapOf("a" to 5_000L))
        c.passaA("a", 1_000, oggi, 50_000_000)
        c.passaA("a", 31_000, oggi, 50_030_000) // controllo periodico
        c.passaA("b", 61_000, oggi, 50_060_000) // a: 5 + 60 s
        c.passaA(null, 181_000, oggi, 50_180_000) // schermo spento, b: 120 s
        c.passaA("a", 900_000, oggi, 50_900_000)
        c.passaA(null, 930_000, oggi, 50_930_000) // a: +30 s
        assertEquals(mapOf("a" to 95L, "b" to 120L), c.secondi())
        // A cavallo della mezzanotte conta solo la parte di oggi.
        c.passaA("a", 1_000_000, oggi, 86_390_000)
        c.passaA(null, 1_030_000, oggi.plusDays(1), 20_000)
        assertEquals(mapOf("a" to 20L), c.secondi())
    }

    @Test
    fun qrDelGenitore() {
        val ok = "eduwisp:collega?server=https%3A%2F%2Fdemo-family.eduwisp.org&codice=ABCDEFGH23"
        assertEquals("https://demo-family.eduwisp.org" to "ABCDEFGH23", CollegaQr.leggi(ok))
        val locale = ok.replace("https%3A%2F%2Fdemo-family.eduwisp.org", "http%3A%2F%2F127.0.0.1%3A8000")
        assertNull(CollegaQr.leggi(locale))
        assertEquals("http://127.0.0.1:8000", CollegaQr.leggi(locale, debug = true)?.first)
        for (q in listOf(null, "", "https://example.org", "eduwisp:collega?", ok.dropLast(1), ok.replace("https", "http"), "eduwisp:collega?server=%zz&codice=ABCDEFGH23")) {
            assertNull(CollegaQr.leggi(q))
        }
    }

    @Test
    fun schermateDaProteggere() {
        assertTrue(Protezione.daProteggere("com.android.settings", listOf("EduWISP Controllo familiare", "Disinstalla", "Arresto forzato")))
        assertTrue(Protezione.daProteggere("com.google.android.packageinstaller", listOf("EduWISP Controllo familiare", "Vuoi disinstallare questa app?")))
        assertTrue(Protezione.daProteggere("com.android.settings", listOf("Usa EduWISP Controllo familiare")))
        // Altre app nelle impostazioni, o il nostro nome fuori dalle impostazioni: nessun blocco.
        assertFalse(Protezione.daProteggere("com.android.settings", listOf("Gioco", "Disinstalla")))
        assertFalse(Protezione.daProteggere("com.example.chat", listOf("EduWISP Controllo familiare disinstalla")))
        // App in italiano, sistema in inglese: il nome nelle Impostazioni è quello inglese.
        assertTrue(Protezione.daProteggere("com.android.settings", listOf("EduWISP Family Control", "Uninstall")))
    }

    @Test
    fun pin() {
        assertTrue(Pin.valido("482913"))
        assertFalse(Pin.valido("1234")) // troppo corto
        assertFalse(Pin.valido("12a456"))
        assertTrue(Pin.banale("111111"))
        assertTrue(Pin.banale("123456"))
        assertTrue(Pin.banale("987654"))
        assertFalse(Pin.banale("482913"))
        val h = Pin.hash("482913", giri = 1000) // pochi giri solo per la velocità del test
        assertTrue(h.startsWith("v2:1000:"))
        assertTrue(Pin.verifica("482913", h))
        assertFalse(Pin.verifica("482914", h))
        assertFalse(Pin.verifica("482913", null))
        assertFalse(Pin.verifica("482913", "rotto"))
        assertTrue(Pin.daAggiornare(h))
    }

    @Test
    fun pinFormatoVecchio() {
        // PIN di 4 cifre salvato dalla versione 0.1.x: vale ancora e va ricalcolato.
        val sale = ByteArray(16) { it.toByte() }
        val spec = javax.crypto.spec.PBEKeySpec("2468".toCharArray(), sale, 120_000, 256)
        val vecchio = java.util.Base64.getEncoder().let {
            it.encodeToString(sale) + ":" + it.encodeToString(
                javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,
            )
        }
        assertTrue(Pin.verifica("2468", vecchio))
        assertTrue(Pin.daAggiornare(vecchio))
    }

    @Test
    fun api() {
        val chiamate = mutableListOf<Triple<String, String?, String?>>()
        val api = FamilyApi("https://demo.example/", { "tel.segreto" }) { metodo, url, token, corpo ->
            chiamate += Triple("$metodo $url", token, corpo)
            200 to json
        }
        val r = api.stato(Posizione(40.66, 16.6, 20), listOf(UsoApp("com.example.video", "Video", 1200)), mapOf("admin" to true), "0.1.0")
        assertTrue(r is Esito.Ok && r.valore.figlio == "Luca")
        val (url, token, corpo) = chiamate.single()
        assertEquals("POST https://demo.example/api/family/v1/telefono/stato", url)
        assertEquals("tel.segreto", token)
        val c = JSONObject(corpo!!)
        assertEquals(40.66, c.getJSONObject("posizione").getDouble("lat"), 0.0)
        assertEquals(1200, c.getJSONArray("uso").getJSONObject(0).getInt("secondi"))
        assertTrue(c.getJSONObject("protezioni").getBoolean("admin"))
        // Senza posizione il campo non c'è proprio.
        api.stato(null, emptyList(), emptyMap(), "0.1.0")
        assertFalse(JSONObject(chiamate.last().third!!).has("posizione"))
    }

    @Test
    fun erroriDellApi() {
        val api = FamilyApi("https://demo.example", { null }) { _, _, _, _ -> 403 to """{"errore":"Codice non valido o scaduto."}""" }
        assertEquals(Esito.Errore(403, "Codice non valido o scaduto."), api.collega("X", "m", "v"))
        val offline = FamilyApi("https://demo.example", { null }) { _, _, _, _ -> throw IOException("rete assente") }
        assertTrue(offline.regole() is Esito.Rete)
    }

    @Test
    fun impostazioniDiUnaMarcaSconosciuta() {
        val testi = listOf(Protezione.NOMI.first(), "Disinstalla")
        assertFalse(Protezione.daProteggere("com.marca.impostazioni", testi))
        assertTrue(Protezione.daProteggere("com.marca.impostazioni", testi, impostazioni = setOf("com.marca.impostazioni")))
    }

    @Test
    fun telefonoMaiBloccato() {
        // Pausa, blocco esplicito e tempo finito insieme: l'app per chiamare resta libera.
        val r = Regole(limiteGiornaliero = 0, pausaFino = java.time.Instant.MAX, appBloccate = setOf("com.android.contacts"), notteDalle = java.time.LocalTime.MIN, notteFino = java.time.LocalTime.MAX)
        assertNull(Decisore.valuta("com.android.contacts", r, emptyMap(), java.time.LocalTime.NOON, java.time.Instant.EPOCH, setOf("com.android.contacts")))
    }

    @Test
    fun pinSuAndroid7() {
        // Il calcolo veloce per Android 7 deve dare lo stesso risultato del sistema, anche con i giri veri.
        val fabbrica = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        for ((pin, giri) in listOf("482915" to 1, "482915" to 2, "482915" to 1000, "482915738261" to 4096, "482915" to Pin.GIRI)) {
            val sale = ByteArray(16) { (it * 7 + giri).toByte() }
            val sistema = fabbrica.generateSecret(javax.crypto.spec.PBEKeySpec(pin.toCharArray(), sale, giri, 256)).encoded
            org.junit.Assert.assertArrayEquals("$pin/$giri", sistema, Pin.derivaConHmac(pin, sale, giri))
        }
    }

    private fun decidi(p: String, r: Regole, uso: Map<String, Long>) =
        Decisore.valuta(p, r, uso, java.time.LocalTime.of(16, 0), java.time.Instant.EPOCH)

    @Test
    fun tempoUnicoTraDispositivi() {
        val r = Regole(limiteGiornaliero = 60, usoAltri = mapOf("video" to 3000L))
        assertEquals(600L, Decisore.rimanenti(emptyMap(), r))
        assertEquals(Motivo.LIMITE_GIORNALIERO, decidi("gioco", r, mapOf("gioco" to 600L)))
        // Il limite specifico conta solo l'uso su questo dispositivo.
        val d = Regole(limiteDispositivo = 10, usoAltri = mapOf("gioco" to 3000L))
        assertNull(decidi("gioco", d, mapOf("gioco" to 599L)))
        assertEquals(Motivo.LIMITE_DISPOSITIVO, decidi("gioco", d, mapOf("gioco" to 600L)))
    }

    @Test
    fun extraSoloPerUnaApp() {
        val extra = mapOf("video" to listOf(org.eduwisp.family.regole.ExtraApp(1800, 15), org.eduwisp.family.regole.ExtraApp(2700, 10)))
        val r = Regole(limiteGiornaliero = 60, tempoExtraApp = extra)
        val uso = mapOf("video" to 2400L, "gioco" to 1800L)
        assertNull(decidi("video", r, uso))
        // I minuti extra di «video» non regalano né tolgono tempo alle altre app.
        assertEquals(3600L, Decisore.usoTotale(uso, r))
        assertEquals(Motivo.LIMITE_GIORNALIERO, decidi("gioco", r, uso))
        assertEquals(Motivo.LIMITE_GIORNALIERO, decidi("video", r, uso + ("video" to 3300L)))
        // Si somma al limite dell'app, apre a tempo un'app bloccata e non supera la pausa.
        val l = Regole(limitiApp = mapOf("video" to 30), tempoExtraApp = extra)
        assertNull(decidi("video", l, mapOf("video" to 3299L)))
        assertEquals(Motivo.LIMITE_APP, decidi("video", l, mapOf("video" to 3300L)))
        assertNull(decidi("video", l.copy(appBloccate = setOf("video")), uso))
        assertEquals(Motivo.BLOCCATA, decidi("video", l.copy(appBloccate = setOf("video")), mapOf("video" to 3300L)))
        assertEquals(Motivo.PAUSA, decidi("video", l.copy(pausaFino = java.time.Instant.MAX), uso))
    }

    @Test
    fun extraDiIeriNonVale() {
        val ieri = java.time.LocalDate.of(2026, 12, 1)
        val r = Regole(
            giorno = ieri, tempoExtraOggi = 30, limiteDispositivo = 45, usoAltri = mapOf("video" to 60L),
            tempoExtraApp = mapOf("video" to listOf(org.eduwisp.family.regole.ExtraApp(0, 15))),
        )
        assertEquals(r, Regole.da(org.json.JSONObject(r.json().toString())))
        assertEquals(r, r.per(ieri))
        assertEquals(Regole(giorno = ieri, limiteDispositivo = 45), r.per(ieri.plusDays(1)))
    }

    @Test
    fun `il pulsante di emergenza c e solo quando e fermo tutto il dispositivo`() {
        assertEquals(
            setOf(Motivo.PAUSA, Motivo.NOTTE, Motivo.LIMITE_GIORNALIERO, Motivo.LIMITE_DISPOSITIVO),
            Motivo.values().filter { it.tutto }.toSet(),
        )
    }

    @Test
    fun chiamateEmergenzeERubrica() {
        val r = Regole(bloccaChiamate = true, numeriConsentiti = listOf(Contatto("Mamma", "+393330000001"), Contatto("Nonni", "0835000002")))
        assertEquals(r, Regole.da(JSONObject(r.json().toString())))
        // Le emergenze passano sempre, anche con la rubrica vuota o con il numero nascosto.
        for (n in listOf("112", "113", "115", "118", "114", "19696", "1522", "+39112", "#31#112")) {
            assertTrue(n, Chiamate.puoPartire(n, r))
            assertTrue(n, Chiamate.puoPartire(n, Regole(bloccaChiamate = true)))
        }
        assertTrue(Chiamate.puoPartire("110", r, emergenzaDelTelefono = true))
        for (n in listOf("3330000001", "+39 333 000 0001", "0039 333-0000001", "*31#3330000001", "0835 000002")) {
            assertTrue(n, Chiamate.puoPartire(n, r))
        }
        for (n in listOf("3339999999", "+443330000001", "33300000011", "112333", "1123330000009", "3339999999#", "333*9999999", "118,3339999999")) {
            assertFalse(n, Chiamate.puoPartire(n, r))
        }
        assertTrue(Chiamate.puoPartire("*123#", r)) // codice dell'operatore
        assertTrue(Chiamate.puoPartire("3339999999", Regole())) // blocco spento
    }

    @Test
    fun preavvisoPrimaDelBlocco() {
        val mezzogiorno = LocalTime.NOON
        val r = Regole(limitiApp = mapOf("video" to 30), limiteGiornaliero = 120)
        // 28 minuti di video: mancano 2 minuti al limite dell'app.
        assertEquals(120L to Motivo.LIMITE_APP, Decisore.primaDelBlocco("video", r, mapOf("video" to 28 * 60L), mezzogiorno))
        // Il tempo di oggi finisce prima di quello dell'app.
        val uso = mapOf("video" to 10 * 60L, "gioco" to 109 * 60L)
        assertEquals(60L to Motivo.LIMITE_GIORNALIERO, Decisore.primaDelBlocco("video", r, uso, mezzogiorno))
        // La notte che inizia tra 90 secondi.
        val notte = Regole(notteDalle = LocalTime.of(12, 1, 30), notteFino = LocalTime.of(7, 0))
        assertEquals(90L to Motivo.NOTTE, Decisore.primaDelBlocco("libro", notte, emptyMap(), mezzogiorno))
        // Nessun limite, o app essenziale: niente preavviso.
        assertNull(Decisore.primaDelBlocco("libro", Regole(), emptyMap(), mezzogiorno))
        assertNull(Decisore.primaDelBlocco("com.android.dialer", r, mapOf("com.android.dialer" to 99_999L), mezzogiorno))
    }
}
