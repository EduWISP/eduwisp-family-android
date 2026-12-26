// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family

import org.eduwisp.family.filtro.Bloom
import org.eduwisp.family.filtro.Decisione
import org.eduwisp.family.filtro.Dns
import org.eduwisp.family.filtro.FiltroWeb
import org.eduwisp.family.filtro.Funzioni
import org.eduwisp.family.filtro.GENITORE
import org.eduwisp.family.filtro.InfoLista
import org.eduwisp.family.filtro.Ip
import org.eduwisp.family.filtro.RicercaSicura
import org.eduwisp.family.filtro.Udp
import org.eduwisp.family.filtro.decidi
import org.eduwisp.family.filtro.dominiDi
import org.eduwisp.family.regole.Regole
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** Filtro web per età (ADR-0042): formato delle liste uguale al server, decisione, DNS. */
class FiltroWebTest {
    private fun bloom(hex: String, m: Long, k: Int) =
        Bloom(ByteBuffer.wrap(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()), m, k)

    /** Vettore di prova di eduwisp-family (test_bloom_senza_falsi_negativi_e_formato_fisso). */
    private val vettore = bloom("6ffce046", 32, 7)

    @Test
    fun bloomUgualeAlServer() {
        for (n in listOf("esempio.it", "scuola.example", "famiglia.example")) assertTrue(n, vettore.contiene(n))
        assertFalse(vettore.contiene("wikipedia.org"))
    }

    @Test
    fun bloomConInteriGrandiSenzaTraboccare() {
        // m grande: (h1 + i·h2) mod m non deve traboccare né dare indici negativi.
        val m = 8L * 9_000_000
        val b = Bloom(ByteBuffer.allocate((m / 8).toInt()), m, 10)
        assertFalse(b.contiene("esempio.it"))
    }

    @Test
    fun dominiDaCuiDipende() {
        assertEquals(listOf("a.b.esempio.it", "b.esempio.it", "esempio.it"), dominiDi("a.b.esempio.it"))
    }

    private val filtro = FiltroWeb(
        attivo = true,
        categorie = listOf("adulti"),
        consentiti = setOf("scuola.example"),
        bloccati = setOf("vietato.example"),
        ricercaSicura = listOf(RicercaSicura(setOf("www.google.com"), "forcesafesearch.google.com")),
        dohSpento = setOf("use-application-dns.net"),
    )

    @Test
    fun ordineDellaDecisione() {
        val liste = mapOf("adulti" to vettore, FiltroWeb.DOH to bloom("00000000", 32, 7))
        assertEquals(Decisione.Blocca("adulti"), decidi("www.esempio.it.", filtro, liste))
        assertEquals(Decisione.Blocca("adulti"), decidi("ESEMPIO.IT", filtro, liste))
        // Il genitore consente un sito anche se è nella lista.
        assertEquals(Decisione.Consenti, decidi("www.scuola.example", filtro, liste))
        assertEquals(Decisione.Blocca(GENITORE), decidi("m.vietato.example", filtro, liste))
        assertEquals(Decisione.Riscrivi("forcesafesearch.google.com"), decidi("www.google.com", filtro, liste))
        assertEquals(Decisione.Inesistente, decidi("use-application-dns.net", filtro, liste))
        assertEquals(Decisione.Consenti, decidi("wikipedia.org", filtro, liste))
        assertEquals(Decisione.Consenti, decidi("localhost", filtro, liste))
        // Categoria non bloccata per questa età: la lista non conta.
        assertEquals(Decisione.Consenti, decidi("esempio.it", filtro.copy(categorie = emptyList()), liste))
        assertEquals(Decisione.Consenti, decidi("esempio.it", filtro.copy(attivo = false), liste))
    }

    @Test
    fun pubblicitaSilenziosaDopoLeAltreCategorie() {
        // Lo stesso vettore come lista della pubblicità e degli adulti: vince la categoria non silenziosa.
        val f = filtro.copy(categorie = listOf("pubblicita", "adulti"), silenziose = setOf("pubblicita"))
        val liste = mapOf("adulti" to vettore, "pubblicita" to vettore)
        assertEquals(Decisione.Blocca("adulti"), decidi("esempio.it", f, liste))
        val soloPub = f.copy(categorie = listOf("pubblicita"))
        assertEquals(Decisione.Blocca("pubblicita"), decidi("esempio.it", soloPub, liste))
    }

    @Test
    fun silenzioseLetteDalServer() {
        val j = JSONObject(
            """{"attivo": true, "categorie": ["adulti", "pubblicita"], "silenziose": ["pubblicita"],
               "liste": {"pubblicita": {"versione": "v1", "bit": 32, "funzioni": 7}}}""",
        )
        val f = FiltroWeb.da(j)
        // Questa build (fuori dai negozi) blocca la pubblicità.
        assertTrue(Funzioni.elenco.contains("pubblicita"))
        assertEquals(listOf("adulti", "pubblicita"), f.categorie)
        assertEquals(setOf("pubblicita"), f.silenziose)
        assertEquals(f, FiltroWeb.da(f.json()))
    }

    @Test
    fun domandaERisposteDns() {
        val q = Dns.richiesta(0x1234, "www.esempio.it", Dns.A)
        val d = Dns.domanda(q)
        assertNotNull(d)
        assertEquals("www.esempio.it", d!!.nome)
        assertEquals(Dns.A, d.tipo)
        assertEquals(0x1234, d.id)
        val r = Dns.risposta(q, d, 3)
        assertEquals(0x12, r[0].toInt())
        assertEquals(0x81, r[2].toInt() and 0xff) // risposta, ricorsione chiesta
        assertEquals(3, r[3].toInt() and 0x0f) // nome inesistente
        assertNull(Dns.domanda(r)) // una risposta non è una domanda
    }

    @Test
    fun ricercaSicuraConAlias() {
        val q = Dns.richiesta(7, "www.google.com", Dns.A)
        val d = Dns.domanda(q)!!
        val ip = byteArrayOf(216.toByte(), 239.toByte(), 38, 120)
        val r = Dns.alias(q, d, "forcesafesearch.google.com", listOf(ip))
        assertEquals(2, Dns.u16(r, 6)) // CNAME + A
        assertArrayEquals(ip, Dns.indirizzi(r, r.size, Dns.A).single())
    }

    @Test
    fun pacchettoIpAndataERitorno() {
        val dati = Dns.richiesta(1, "esempio.it", Dns.A)
        val udp = Udp(byteArrayOf(10, 111, 222.toByte(), 1), 40000, byteArrayOf(10, 111, 222.toByte(), 2), 53, dati)
        // La risposta a se stessa scambiata è una richiesta dal telefono al DNS finto.
        val p = Ip.risposta(Udp(udp.destinazione, 53, udp.sorgente, 40000, ByteArray(0)), dati)
        val letto = Ip.leggi(p, p.size)!!
        assertEquals(53, letto.portaDestinazione)
        assertEquals(40000, letto.portaSorgente)
        assertArrayEquals(dati, letto.dati)
        assertEquals(0, Ip.checksum(p, 0, 20)) // intestazione con checksum corretto
    }

    @Test
    fun regoleConFiltroWebAndataERitorno() {
        val j = JSONObject()
            .put("versione", 3)
            .put(
                "filtro_web",
                JSONObject("""{"attivo":true,"fascia":"fino_13","categorie":["adulti","social"],"nomi_categorie":{"adulti":"contenuti per adulti","social":"social network"},"consentiti":["scuola.example"],"bloccati":[],"liste":{"adulti":{"versione":"abc","bit":64,"funzioni":7,"nomi":3,"byte":8}},"ricerca_sicura":[{"nomi":["www.google.com"],"verso":"forcesafesearch.google.com"}],"doh_spento":["use-application-dns.net"]}"""),
            )
        val r = Regole.da(j)
        assertTrue(r.filtroWeb.attivo)
        assertEquals(InfoLista("abc", 64, 7), r.filtroWeb.liste["adulti"])
        assertEquals("social network", r.filtroWeb.nomiCategorie["social"])
        assertEquals(r.filtroWeb, Regole.da(r.json()).filtroWeb)
        // Server vecchio, senza filtro: spento.
        assertFalse(Regole.da(JSONObject().put("versione", 1)).filtroWeb.attivo)
    }
}
