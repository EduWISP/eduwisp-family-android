// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.eduwisp.family.api.FamilyApi
import org.eduwisp.family.regole.Pin
import org.eduwisp.family.regole.Regole
import org.json.JSONException
import org.json.JSONObject
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Dati dell'app sul telefono: server, credenziale (cifrata con il Keystore), ultime regole,
 * hash del PIN del familiare. Niente posizioni né storico d'uso: si inviano e basta.
 */
class Archivio(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("family", Context.MODE_PRIVATE)

    var server: String
        get() = prefs.getString("server", SERVER_PREDEFINITO)!!
        set(v) = prefs.edit().putString("server", v.trim().trimEnd('/')).apply()

    var token: String?
        get() = prefs.getString("token", null)?.let(Cifratura::decifra)
        set(v) = prefs.edit().putString("token", v?.let(Cifratura::cifra)).apply()

    val collegato: Boolean get() = token != null

    /** Collegamento arrivato con il QR del provisioning (ADR-0039), da fare alla prima apertura. */
    var collegaInAttesa: String?
        get() = prefs.getString("collega_in_attesa", null)
        set(v) = prefs.edit().apply { if (v == null) remove("collega_in_attesa") else putString("collega_in_attesa", v) }.apply()

    var regole: Regole
        get() = prefs.getString("regole", null)?.let {
            try {
                Regole.da(JSONObject(it))
            } catch (e: JSONException) {
                null
            }
        }?.per(LocalDate.now()) ?: Regole()
        set(v) {
            val e = prefs.edit().putString("regole", v.json().toString())
            // PIN nuovo o cambiato dal genitore: sostituisce quello sul telefono.
            if (v.pin != null && v.pin != prefs.getString("pin_server", null)) {
                e.putString("pin", v.pin).putString("pin_server", v.pin).putInt("errori_pin", 0)
                    .putLong("pin_bloccato_fino", 0).putBoolean("pin_corto", false)
            }
            e.apply()
        }

    /** Il PIN arriva dall'app del genitore: qui non si cambia. */
    val pinDelGenitore: Boolean get() = prefs.getString("pin_server", null) != null

    /** L'app è rimasta a lungo senza comunicare: conviene toglierla dal risparmio batteria. */
    var batteriaConsigliata: Boolean
        get() = prefs.getBoolean("batteria_consigliata", false)
        set(v) = prefs.edit().putBoolean("batteria_consigliata", v).apply()

    /** Ultimo contatto riuscito con il server (ms). */
    var ultimoContatto: Long
        get() = prefs.getLong("ultimo_contatto", 0)
        set(v) = prefs.edit().putLong("ultimo_contatto", v).apply()

    /** Prima configurazione finita: da qui in poi le protezioni spente si segnalano. */
    var configurato: Boolean
        get() = prefs.getBoolean("configurato", false)
        set(v) = prefs.edit().putBoolean("configurato", v).apply()

    val haPin: Boolean get() = prefs.getString("pin", null) != null

    /** Il PIN in uso è più corto del minimo attuale: l'Area genitore suggerisce di cambiarlo. */
    val pinCorto: Boolean get() = prefs.getBoolean("pin_corto", false)

    fun impostaPin(pin: String) {
        require(Pin.valido(pin) && !Pin.banale(pin))
        prefs.edit().putString("pin", Pin.hash(pin)).putInt("errori_pin", 0).putBoolean("pin_corto", false).apply()
    }

    /** Dopo 5 errori il PIN si blocca per un minuto, poi per tempi crescenti. */
    fun attesaPinMs(adesso: Long = System.currentTimeMillis()): Long =
        (prefs.getLong("pin_bloccato_fino", 0) - adesso).coerceAtLeast(0)

    fun verificaPin(pin: String, adesso: Long = System.currentTimeMillis()): Boolean {
        if (attesaPinMs(adesso) > 0) return false
        val salvato = prefs.getString("pin", null)
        if (Pin.verifica(pin, salvato)) {
            val e = prefs.edit().putInt("errori_pin", 0)
            // PIN impostato con i parametri vecchi: si ricalcola con quelli nuovi.
            if (Pin.daAggiornare(salvato)) e.putString("pin", Pin.hash(pin))
            e.putBoolean("pin_corto", pin.length < Pin.MIN)
            e.apply()
            return true
        }
        val errori = prefs.getInt("errori_pin", 0) + 1
        val e = prefs.edit().putInt("errori_pin", errori)
        if (errori >= 5) e.putLong("pin_bloccato_fino", adesso + 60_000L * (1 shl (errori - 5).coerceAtMost(6)))
        e.apply()
        return false
    }

    /** Dopo il PIN giusto le impostazioni restano libere per qualche minuto. */
    var sbloccatoFino: Long
        get() = prefs.getLong("sbloccato_fino", 0)
        set(v) = prefs.edit().putLong("sbloccato_fino", v).apply()

    fun sbloccato(adesso: Long = System.currentTimeMillis()) = adesso < sbloccatoFino

    /** Il familiare ha consentito la disinstallazione con il PIN, sul telefono. */
    var rimozioneConPin: Boolean
        get() = prefs.getBoolean("rimozione_con_pin", false)
        set(v) = prefs.edit().putBoolean("rimozione_con_pin", v).apply()

    val protetta: Boolean get() = collegato && configurato && regole.protetta && !rimozioneConPin

    /** Dimentica tutto (prima della disinstallazione consentita). */
    fun cancella() = prefs.edit().clear().apply()

    fun api() = FamilyApi(server, { token })

    companion object {
        const val SERVER_PREDEFINITO = "https://demo-family.eduwisp.org"
        const val SBLOCCO_MS = 5 * 60_000L
    }
}

private object Cifratura {
    private const val ALIAS = "eduwisp-family-token"
    private const val T = "AES/GCM/NoPadding"

    private fun chiave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return g.generateKey()
    }

    fun cifra(testo: String): String {
        val c = Cipher.getInstance(T).apply { init(Cipher.ENCRYPT_MODE, chiave()) }
        return Base64.encodeToString(c.iv + c.doFinal(testo.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    fun decifra(dati: String): String? = try {
        val b = Base64.decode(dati, Base64.NO_WRAP)
        val c = Cipher.getInstance(T)
        c.init(Cipher.DECRYPT_MODE, chiave(), GCMParameterSpec(128, b, 0, 12))
        String(c.doFinal(b, 12, b.size - 12), Charsets.UTF_8)
    } catch (e: java.security.GeneralSecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
