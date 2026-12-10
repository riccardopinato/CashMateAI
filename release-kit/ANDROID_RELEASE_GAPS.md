# CashMate AI — blocchi Android e QA prima di Play

Fonte `a0c9ee1740d32e80f9a7d895cfaa5bf259aa4019`, package storico `com.aistudio.cashmate.aqzwlx`. Stato `SOURCE_ONLY_RELEASE_GAPS`, nessun AAB certificato.

- [ ] Android Gradle targetSdk=36, compileSdk 36.1 e package storico com.aistudio.cashmate.aqzwlx: accertare fingerprint e firma di aggiornamento storica.
- [ ] Room legacy user_version <6 non coperto da migrazioni validate; non distribuire upgrade a utenti esistenti senza fixture, backup e test recoverable.
- [ ] Cloud, Google sign-in, AI Coach e Premium temporaneamente non configurati; verificare che nessuna UI o scheda li prometta funzionanti.
- [ ] QA cifratura e ripristino locale, dati finanziari, offline e cancellazione di transazioni; regressione process death/upgrade.
- [ ] Verificare dipendenze Firebase installate e possibili flussi di SDK anche se l'app non avvia login.

- [ ] Documentare AAB firmato da build unica, SHA-256, certificato, versionCode e provenienza CI.
- [ ] Eseguire install/upgrade senza perdita di dati, permission denial, process death e restore su dispositivo reale; registrare artifact esatto.
- [ ] Prima della pubblicazione: policy HTTPS, Data Safety veritiera, classificazione target/età, screenshot veri, supporto e autorizzazione del titolare.
