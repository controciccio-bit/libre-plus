# GlucoPulse Gemini Proxy

Piccolo server proxy (zero dipendenze esterne, Node.js 20+) che custodisce la tua `GEMINI_API_KEY` lato server e riceve richieste da GlucoPulse su `/analyze-meal`.

## 1. Deploy rapido su Google Cloud Run (consigliato, HTTPS incluso)

Dalla cartella `proxy/` esegui:

```bash
gcloud run deploy glucopulse-proxy \
  --source . \
  --region europe-west1 \
  --allow-unauthenticated \
  --set-env-vars GEMINI_API_KEY=LA_TUA_CHIAVE_AI_STUDIO,PROXY_APP_TOKEN=UN_TOKEN_A_SCELTA
```

Al termine riceverai un URL HTTPS del tipo:
`https://glucopulse-proxy-xxxxx.a.run.app`

## 2. Collegamento a GlucoPulse

- **Per tutti gli utenti dell'APK (senza far inserire nulla nell'app):** imposta `GEMINI_PROXY_URL` (e l'eventuale `GEMINI_PROXY_TOKEN`) nei **Secrets** di GitHub Actions o di AI Studio prima di compilare l'APK. La tua `GEMINI_API_KEY` non entrerà mai nel file APK.
- **Oppure sul singolo telefono:** inserisci l'URL del proxy in **Parametri → Server Proxy Gemini** dentro l'app.
