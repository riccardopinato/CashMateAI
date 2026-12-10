# CashMate AI — dati e SDK, matrice preliminare

**SOURCE_ONLY_DATA_FLOW_INVENTORY / NOT APPROVED.** `riccardopinato/CashMateAI@a0c9ee1740d32e80f9a7d895cfaa5bf259aa4019`. NON è una dichiarazione Data Safety inviata in Play Console né una privacy policy pubblica.

| Campo | Rischio da verificare su artifact e runtime |
|---|---|
| 1 | Room v6 conserva movimenti finanziari, saldi, conti e note; migrazioni legacy e modalità backup ancora non accettate su release. |
| 2 | Firebase Auth, Firestore, Firebase AI, AppCheck e networking sono presenti nelle dipendenze, ma README dichiara cloud/OAuth/AI sospesi nel recovery: verificare codice release e traffico, non inferire assenza di raccolta. |
| 3 | Esportazione locale cifrata e ripristino su archivio vuoto: verificare cifratura chiave, metadati, file scelti con SAF, cancellazione e perdita dispositivo. |
| 4 | L'app registra la possibilità di account, pur con provider esterni inattivi: per riattivare occorrono cancellazione account e dati remoti in-app e link web. |

Fonti lette: `README.md`, `app/build.gradle.kts`, `app/src/main/java/com/example/data/local/AppDatabase.kt`, `app/src/main/java/com/example/data/remote/SyncManager.kt`.

- [ ] Merged manifest, SDK transitivi, dati su dispositivo e remoti, retention/cancellazione, traffico endpoint e backup con AAB esatto.
- [ ] Informativa specifica HTTPS e in-app, eventuale account deletion web/in-app, valutazione giuridica sui dati personali e i dati dei minori dove presenti.
- [ ] Nessuna affermazione di zero raccolta, cloud attivo o cifratura end-to-end senza verifiche del candidato.
- [ ] Tutti i gate del Release Kit conservano lo stato NOT_VERIFIED o N/A solo dichiarato.
