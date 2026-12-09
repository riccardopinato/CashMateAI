# CashMate AI — fascicolo Android Google Play (preparazione)

Checklist PDF App Factory 09/12/2026, sez. 1–12. Snapshot 14035dbfd630d860da83adad08ba216cbcb31b7c, non un artifact distribuito. 0 gate PASS, compilazione Play e dichiarazioni legali NON eseguite.

## Specificità
- [ ] RISCHIO IDENTITA': package storico com.aistudio.cashmate.aqzwlx, diverso dalla riscrittura temporanea com.riccardopinato.cashmateai; accertare scelta finale/firma e protezione aggiornamenti.
- [ ] Dati finanziari Room v6: test migrazioni da DB legacy, backup e ripristino senza cancellare movimenti, entrate e saldi.
- [ ] Firebase Auth/Firestore/AI SDK presenti nel Gradle ma il README dichiara cloud/OAuth/AI Coach in recovery disabilitati senza provider; non dichiarare funzioni attive né privacy zero.
- [ ] Se login o cloud viene sbloccato: inventariare transazioni personali, condivisione/transfers, token OAuth, retention, sicurezza, account deletion web/in-app e diritti GDPR.
- [ ] Premium non attivo nel recovery; nessuna descrizione di acquisti o investimenti/consigli finanziari certificati prima dell'implementazione reale.

## Per ogni pubblicazione
- [ ] Account verificato, privacy legal entity, trader/merchant, fiscalità e prezzi approvati dal titolare.
- [ ] Identificatore Android definitivo, targetSdk/manifest merged/SDK, build firmata AAB, SHA, Play App Signing e aggiornamento conservativo.
- [ ] Inventario completo di dati, terze parti, storage, backup, account/cloud/ads/AI e ogni permesso Android sensibile.
- [ ] Privacy HTML HTTPS pubblicata e in-app, GDPR/diritti, Data Safety nel portale, ad/age content/IARC e cancellazione account se dovuta.
- [ ] Diritti materiali (immagini, marchi, SDK, font), listing onesto, grafica Store e screenshot fisici.
- [ ] Play Internal Testing e closed test se applicabile, QA fisica, evidence bound e rollout solo con OK owner.

Flag dichiarati dal sorgente, da verificare su AAB: {"accounts":true,"ads":false,"in_app_purchases":false,"cloud_sync":true,"foreground_service":false,"sensitive_permissions":false}. Nessun URL fittizio.
