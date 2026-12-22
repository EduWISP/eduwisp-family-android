# Privacy — eduwisp-family-android

Documento vivo: va aggiornato a ogni modifica che riguarda dati personali. Decisione: [ADR-0024](https://eduwisp.org/docs/decisioni/0024-controllo-familiare-completo/).

## Dati trattati

| Dato | Dove va | Quanto resta | Perché |
|---|---|---|---|
| Posizione attuale (latitudine, longitudine, precisione) | server Family Control | **solo l'ultima**, sovrascritta a ogni invio; non si invia se il genitore la spegne per quel dispositivo (sui tablet parte spenta); cancellata se il maggiorenne revoca il consenso | la famiglia vede dove si trova il telefono adesso |
| Minuti di uso di oggi per app (nome del pacchetto e nome dell'app) | server | 30 giorni | tempo d'uso e limiti |
| App installate con un'icona (pacchetto e nome) | server | solo l'elenco attuale | il genitore decide app per app |
| Stato delle protezioni (accessibilità, amministratore, posizione, dati di utilizzo, notifiche: sì/no) | server | ultimo stato | avvisi al genitore |
| Richieste di tempo extra (minuti, nota facoltativa) e di disinstallazione | server | come le richieste del server | decisione del genitore |
| Modello del telefono e versione dell'app | server | finché il telefono è collegato | riconoscere il telefono |
| Credenziale del telefono | solo sul telefono, cifrata con il Keystore | finché l'app è installata | autenticarsi |
| PIN del genitore (almeno 6 cifre) | solo sul telefono, come hash PBKDF2-SHA256 con sale e 600.000 giri | finché l'app è installata | protezione |
| Uso di oggi sugli altri dispositivi collegati del figlio (secondi per app) | dal server al telefono, con le regole | si ignora dal giorno dopo e si sovrascrive al contatto successivo | limite di tempo unico |
| Regole ricevute | solo sul telefono | ultime regole | funzionare anche senza rete |
| **Siti bloccati dal filtro web**: solo il nome del sito e la categoria (ADR-0042) | server | 30 giorni | avviso al genitore e riepilogo |
| Richieste di aprire un sito bloccato | server | 30 giorni | decisione del genitore |
| Liste del filtro web (filtri di Bloom per categoria, uguali per tutti) | dal server della famiglia al telefono | finché il filtro è acceso | bloccare i siti per età |

- **Filtro web** (ADR-0042): una VPN **locale** riceve solo le richieste DNS (i nomi dei siti) e le risolve sul telefono; il resto del traffico non passa dalla VPN. Nessuna cronologia: al server arriva solo il nome di un sito **bloccato**, mai le pagine né i siti aperti. Il figlio vede le categorie bloccate e riceve una notifica a ogni blocco.
- **Non** si leggono né si inviano messaggi, foto, chiamate, contatti, siti visitati o testo digitato. Il servizio di accessibilità legge solo il nome dell'app in primo piano e, **solo nelle Impostazioni**, i testi della schermata per riconoscere quelle di rimozione; non registra né invia nulla.
- **Mai nascosta**: notifica sempre visibile con chi vede la posizione; nessuno storico delle posizioni.
- Dai 18 anni la posizione si invia solo con il consenso del ragazzo, che può revocarlo in ogni momento; l'app si toglie liberamente.
- Solo HTTPS e solo autorità di certificazione di sistema (un certificato aggiunto sul telefono non basta per intercettare); per i server del progetto le chiavi delle radici sono fissate. Niente backup; nessuna statistica, pubblicità o libreria di terzi; nessun servizio Google.

Il trattamento è svolto dai genitori per la cura del figlio minore; l'informativa e i dettagli sul server sono in [eduwisp-family](https://github.com/EduWISP/eduwisp-family/blob/main/PRIVACY.md) e nell'ADR-0024.

---

🇬🇧 *Sent to the family-control server: current location only (overwritten, no history), today's minutes per app (kept 30 days), protection status, extra-time and removal requests, phone model and app version. Kept on the phone only: the device credential (Keystore-encrypted), the parent PIN hash, the latest rules. Web filter: a local VPN sees only DNS names and resolves them on the phone; only the names of blocked sites reach the server (30 days). Messages, photos, calls, contacts, browsing and typing are never read. Never hidden: a permanent notification says who sees the location. From 18, location only with consent. HTTPS only, no backup, no analytics or third-party libraries, no Google services.*
