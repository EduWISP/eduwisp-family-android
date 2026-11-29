# eduwisp-family-android — sviluppatori

🇬🇧 *English summary at the end.*

## Struttura

| Pacchetto | Contenuto |
|---|---|
| `regole/` | logica pura, provata sulla JVM: `Regole` (JSON del server), `Decisore` (app consentita adesso?), `Uso` (tempo in primo piano dagli eventi), `Protezione` (schermate di rimozione), `Pin` (PBKDF2) |
| `api/` | client di `/api/family/v1/telefono/…` ([eduwisp-family](https://github.com/EduWISP/eduwisp-family/blob/main/docs/developer/README.md)) |
| `servizio/` | `ServizioControllo` (servizio in primo piano con notifica, invio dello stato ogni 2 minuti), `Guardiano` (accessibilità: regole e PIN), `Amministratore` (device admin senza policy), `Avvio` |
| `ui/` | `MainActivity` (collegamento, configurazione guidata, schermata del figlio), `BloccoActivity` (blocco e PIN) |

Le protezioni spente si segnalano al server solo dopo «Fine configurazione», per non mandare avvisi durante l'installazione.

## Prova sull'emulatore con un server locale

Serve un emulatore **senza** il DPC della scuola (un telefono AOSP, per esempio `system-images;android-35;default;x86_64`). La build di debug accetta `http://10.0.2.2` (il computer visto dall'emulatore); quella di rilascio solo HTTPS.

```sh
# server: progetto di prova di eduwisp-family con ALLOWED_HOSTS che include 10.0.2.2
python -m django migrate && python -m django runserver 0.0.0.0:8000
# codice di collegamento per un figlio fittizio (dalla shell di Django)
services.new_pairing_code(genitore, figlio)

./gradlew assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Nell'app: «Opzioni avanzate» → `http://10.0.2.2:8000`, poi il codice. Per accelerare i permessi:

```sh
P=org.eduwisp.family
for p in POST_NOTIFICATIONS ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION; do adb shell pm grant $P android.permission.$p; done
adb shell appops set $P GET_USAGE_STATS allow
adb shell settings put secure enabled_accessibility_services $P/.servizio.Guardiano
adb shell dpm set-active-admin $P/.servizio.Amministratore
adb emu geo fix 16.60 40.666          # posizione fittizia
adb shell cmd locale set-app-locales $P --locales it-IT
```

Log utili: `adb logcat -s EduWispGuardiano EduWispFamily`.

## Limiti noti

- Senza push (niente Google), le regole arrivano al più entro 2 minuti.
- Il riconoscimento delle schermate di rimozione si basa sui testi: interfacce molto diverse possono sfuggire; resta l'avviso al genitore.
- Modalità provvisoria e ripristino di fabbrica non si possono impedire senza device owner (escluso dall'ADR-0024): il genitore riceve l'avviso «il telefono non comunica».

---

🇬🇧 *Pure logic in `regole/` (JVM-tested), API client in `api/`, Android services in `servizio/` (foreground service with notification, accessibility service for rules and PIN, policy-less device admin), Compose UI in `ui/`. Test on an AOSP phone emulator without the school DPC; the debug build allows `http://10.0.2.2`. Known limits: rules propagate within 2 minutes (no push), removal-screen detection is text-based, safe mode and factory reset cannot be prevented without device owner — the parent is alerted when the phone goes silent.*
