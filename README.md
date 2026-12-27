<p align="center"><img src="https://raw.githubusercontent.com/EduWISP/.github/main/branding/eduwisp-mark.svg" alt="EduWISP" height="72"></p>

# eduwisp-family-android

**Controllo familiare sul telefono del figlio** · *Family control on the child's phone*

App Android da installare sul **telefono personale del figlio**, se la famiglia lo sceglie ([ADR-0024](https://eduwisp.org/docs/decisioni/0024-controllo-familiare-completo/)). Il genitore la collega con un codice creato nell'app EduWISP Famiglia; le regole si decidono lì e il telefono le applica. Server: [eduwisp-family](https://github.com/EduWISP/eduwisp-family). Non ha niente a che fare con il tablet della scuola: la scuola non vede mai questi dati.

| Cosa fa | Come |
|---|---|
| Posizione attuale per la famiglia | ogni 2 minuti, o subito se il telefono si sposta; il server tiene **solo l'ultima** |
| Tempo d'uso per app | dai dati di utilizzo di Android, solo i minuti |
| Limite giornaliero, limiti per app, notte, app bloccate, pausa | servizio di accessibilità: copre l'app con una schermata che spiega il perché |
| Tempo extra | il figlio lo chiede, il genitore decide |
| Protezione dalla disinstallazione | amministratore del dispositivo; le schermate di rimozione chiedono il **PIN del genitore**; avviso al genitore se una protezione si spegne o il telefono smette di comunicare |
| Dai 18 anni | posizione solo con il consenso del ragazzo, app rimovibile liberamente |

**Mai nascosta:** notifica sempre visibile con chi vede la posizione, icona nel launcher, regole e «cosa vedono e cosa no» leggibili dal figlio. Nel manifest è dichiarata come app di controllo parentale (`isMonitoringTool` = `child_monitoring`, norme di Google Play): Play Protect lo segnala a chi usa il telefono. I numeri di emergenza si devono sempre poter chiamare: nessuna regola li blocca mai.

> 🧪 **Stato: prototipo v0.** Provata sull'emulatore Android 15 con un server locale e dati fittizi.

🇬🇧 *Android app for the child's personal phone, optional and chosen by the family (ADR-0024). The parent pairs it with a code from the EduWISP Family app; rules are set there and enforced on the phone: current location only (no history), app usage time, daily and per-app limits, bedtime, blocked apps, instant pause, extra-time requests, uninstall protection with the parent PIN and alerts. Never hidden: a permanent notification says who sees the location. From 18, location only with the young person's consent. **Status: prototype v0.***

## Scelte / Design choices

- Kotlin e Jetpack Compose; **nessun servizio Google** ([ADR-0009](https://eduwisp.org/docs/decisioni/0009-solo-software-libero/)): posizione dal `LocationManager` di Android.
- **Niente azzeramento del telefono né device owner**: è un telefono personale. Una normale app Android non può impedire tutto (modalità provvisoria, ripristino di fabbrica): per questo c'è l'avviso al genitore quando il telefono smette di comunicare.
- Credenziale del telefono cifrata con il Keystore di Android; PIN salvato solo come hash PBKDF2; niente backup.
- Distribuzione **fuori da Google Play** (sito del progetto, F-Droid): le regole di Play sulle app di monitoraggio richiedono una revisione dedicata.

## Compilare / Build

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Versione per i negozi di app (Google Play, App Store), **senza il blocco della pubblicità** che i negozi vietano (ADR-0042): aggiungere `-Peduwisp.negozio=true`. L'app dichiara al server le funzioni che ha, e il genitore vede quali dispositivi non bloccano la pubblicità.

*Store build without ad blocking: add `-Peduwisp.negozio=true`.*

Prova sull'emulatore: [`docs/developer/`](docs/developer/). Guida per le famiglie: [`docs/user/`](docs/user/).

## Privacy

[PRIVACY.md](PRIVACY.md). Il rispetto della normativa su privacy e minori è un vincolo bloccante ([ADR-0008](https://eduwisp.org/docs/decisioni/0008-conformita-normativa/)).

## Licenza / License

**AGPL-3.0-or-later**, con termini aggiuntivi di attribuzione e tutela del nome (sezione 7): vedi [LICENSE](LICENSE) e [NOTICE.md](NOTICE.md). Chi usa o modifica EduWISP deve sempre indicare «Basato su EduWISP» e non può usare il nome e il logo per versioni modificate.

*AGPL-3.0-or-later with additional attribution and trademark terms (section 7): see LICENSE and NOTICE.md.*

I contributi richiedono il [DCO](https://github.com/EduWISP/.github/blob/main/CONTRIBUTING.md#dco) (`git commit -s`).
