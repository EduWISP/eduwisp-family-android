// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.family.servizio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import org.eduwisp.family.BuildConfig
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Aggiornamento automatico firmato da GitHub (ADR-0034). L'app controlla le release, scarica l'APK,
 * verifica che sia firmato con la **stessa chiave** dell'app installata (lo impone anche Android), poi
 * avvisa il genitore tramite il server. Solo dopo l'autorizzazione del genitore propone l'installazione:
 * su un telefono personale resta un ultimo tocco di conferma, perché Android non lascia installare in silenzio.
 */
object Aggiornamenti {
    private const val TAG = "EduWispFamily"
    private const val REPO = "EduWISP/eduwisp-family-android"
    private const val API = "https://api.github.com/repos/$REPO/releases?per_page=10"

    /** Aggiornamento trovato, scaricato e con la firma verificata. */
    data class Trovato(val versione: String, val codice: Long, val sicurezza: Boolean, val file: File)

    // L'elenco delle release va chiesto in JSON: con application/octet-stream GitHub risponde 415.
    private const val ACCETTA_JSON = "application/vnd.github+json"
    private const val ACCETTA_FILE = "application/octet-stream"

    private fun scarica(url: String, limite: Long, accetta: String = ACCETTA_FILE): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "EduWISP-Figlio-Android/${BuildConfig.VERSION_NAME}")
            c.setRequestProperty("Accept", accetta)
            if (c.responseCode != 200) {
                Log.i(TAG, "aggiornamenti: $url risposta ${c.responseCode}")
                return null
            }
            c.inputStream.use { it.readBytesLimit(limite) }
        } catch (e: Exception) {
            Log.i(TAG, "aggiornamenti: $url ${e.message}")
            null
        } finally {
            c.disconnect()
        }
    }

    private fun java.io.InputStream.readBytesLimit(limite: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var tot = 0L
        while (true) {
            val n = read(buf)
            if (n < 0) break
            tot += n
            if (tot > limite) throw java.io.IOException("file troppo grande")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Impronte SHA-256 dei certificati che hanno firmato il pacchetto [pacchetto] (file APK o installato). */
    @Suppress("DEPRECATION", "PackageManagerGetSignatures")
    private fun firmatari(pm: PackageManager, info: android.content.pm.PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        val certs = if (Build.VERSION.SDK_INT >= 28) {
            val si = info.signingInfo ?: return emptySet()
            (if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory) ?: emptyArray()
        } else {
            info.signatures ?: emptyArray()
        }
        return certs.map { md.digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }.toSet()
    }

    private fun nostriFirmatari(ctx: Context): Set<String> {
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        return firmatari(ctx.packageManager, ctx.packageManager.getPackageInfo(ctx.packageName, flag))
    }

    private fun firmatariApk(ctx: Context, percorso: String): Set<String> {
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        return firmatari(ctx.packageManager, ctx.packageManager.getPackageArchiveInfo(percorso, flag))
    }

    /** Cerca su GitHub una versione con codice più alto, la scarica e verifica la firma. null = niente di nuovo. */
    fun controlla(ctx: Context): Trovato? {
        val elenco = scarica(API, 1 shl 20, ACCETTA_JSON)?.toString(Charsets.UTF_8) ?: return null
        val releases = JSONArray(elenco)
        for (i in 0 until releases.length()) {
            val r = releases.getJSONObject(i)
            if (r.optBoolean("draft")) continue
            // La release più recente è proprio questa versione: niente da scaricare.
            if (r.optString("tag_name").removePrefix("v") == org.eduwisp.family.BuildConfig.VERSION_NAME) return null
            val assets = r.optJSONArray("assets") ?: continue
            var apkUrl: String? = null
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                if (a.getString("name").endsWith(".apk")) apkUrl = a.getString("browser_download_url")
            }
            apkUrl ?: continue
            val apk = scarica(apkUrl, 64L shl 20) ?: return null
            val file = File(ctx.cacheDir, "aggiornamento.apk")
            file.writeBytes(apk)
            val info = ctx.packageManager.getPackageArchiveInfo(file.path, 0)
            if (info == null || info.packageName != ctx.packageName) {
                file.delete(); return null
            }
            val codice = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            if (codice <= longVersionCode(ctx)) {
                file.delete(); return null // già aggiornati
            }
            // Deve essere firmato con la nostra stessa chiave: altrimenti è un impostore.
            if (firmatariApk(ctx, file.path).intersect(nostriFirmatari(ctx)).isEmpty()) {
                Log.w(TAG, "aggiornamento rifiutato: firma diversa dalla nostra")
                file.delete(); return null
            }
            val sicurezza = r.optString("body").uppercase().contains("EDUWISP-SICUREZZA")
            return Trovato(info.versionName ?: codice.toString(), codice, sicurezza, file)
        }
        return null
    }

    private fun longVersionCode(ctx: Context): Long {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }

    /** Avvia l'installazione dell'APK già verificato. Su un telefono personale Android chiede conferma. */
    fun installa(ctx: Context, file: File) {
        try {
            val pi = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            // Android 12+: se l'app si è già installata da sola una volta, l'aggiornamento è silenzioso;
            // altrimenti Android chiede un tocco di conferma sul dispositivo (dopo il sì del genitore).
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            val id = pi.createSession(params)
            pi.openSession(id).use { s ->
                s.openWrite("eduwisp", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    s.fsync(out)
                }
                val intent = Intent(ctx, AggiornamentoReceiver::class.java).setAction(AZIONE)
                val flag = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val pending = PendingIntent.getBroadcast(ctx, id, intent, flag)
                s.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            Log.w(TAG, "installazione aggiornamento: ${e.message}")
        }
    }

    const val AZIONE = "org.eduwisp.family.INSTALLA_AGGIORNAMENTO"
}

/** Riceve l'esito dell'installazione: se Android chiede conferma all'utente, apre quella schermata. */
class AggiornamentoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val conferma = @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                conferma?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                conferma?.let { context.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> Log.i("EduWispFamily", "aggiornamento installato")
            else -> Log.w("EduWispFamily", "aggiornamento non installato: " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}
