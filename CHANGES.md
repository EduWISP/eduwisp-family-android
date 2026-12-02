# Changelog — eduwisp-family-android

## Non rilasciato / Unreleased

- 0.1.2 — Sicurezza (ADR-0025): PIN del genitore di almeno 6 cifre, non banale, PBKDF2-SHA256 con 600.000 giri (i PIN già impostati restano validi e si ricalcolano al primo uso, con il suggerimento di allungarli); solo autorità di certificazione di sistema e chiavi delle radici fissate per eduwisp.org; CodeQL e Dependabot. / *0.1.2 — Stronger parent PIN, system CAs only with pinning for eduwisp.org.*
- 0.1.1 — Dichiarata come app di controllo parentale (`isMonitoringTool` = `child_monitoring`), come chiedono le norme di Google Play: Play Protect lo mostra a chi usa il telefono. / *0.1.1 — Declared as a parental-control monitoring tool.*
- 0.1.0 — Prototipo (ADR-0024): collegamento con il codice monouso; configurazione guidata un passo alla volta (PIN del genitore, notifiche, posizione, dati di utilizzo, accessibilità, amministratore, batteria); notifica sempre visibile; invio di posizione attuale, uso di oggi e protezioni; regole applicate (limite giornaliero e per app, notte, app bloccate, pausa) con schermata che spiega il perché; richieste di tempo extra e di disinstallazione; PIN del genitore sulle schermate di rimozione, anche con il sistema in un'altra lingua; consenso del maggiorenne alla posizione; italiano e inglese, lingua sceglibile per app. / *0.1.0 — Prototype.*
