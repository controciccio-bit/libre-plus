import http from 'node:http';
import crypto from 'node:crypto';
import { pathToFileURL } from 'node:url';

const PRIMARY_MODEL = 'gemini-4-hydrogen';
const FALLBACK_MODEL = 'gemini-3.5-flash-lite';
const PRIMARY_TIMEOUT_MS = 25_000;
const FALLBACK_TIMEOUT_MS = 35_000;
const MAX_BODY_BYTES = 6 * 1024 * 1024; // 6 MB
const MAX_PROMPT_CHARS = 8_000;
const MAX_BASE64_CHARS = 5 * 1024 * 1024;
const ALLOWED_IMAGE_MIMES = new Set(['image/jpeg', 'image/png', 'image/webp']);
const TRANSIENT_STATUSES = new Set([429, 503, 504]);

const RATE_LIMIT_WINDOW_MS = 60_000;
const RATE_LIMIT_MAX_REQUESTS = 20;

const SYSTEM_PROMPT_TEXT = [
  'Sei GlucoPulse AI, un assistente nutrizionale ed educativo per il conteggio dei carboidrati (CHO) e la stima matematica orientativa del bolo insulinico in italiano.',
  'Regole fondamentali:',
  "1. Se ricevi una foto, identifica gli alimenti presenti nel piatto, stima le porzioni visive in modo realistico (es. piatto medio di pasta ~80g crudi = ~58g CHO) e usa l'eventuale descrizione testuale dell'utente per affinare grammature o ingredienti nascosti.",
  '2. Se ricevi solo una descrizione testuale, scomponi comunque i singoli alimenti e stima i carboidrati totali con precisione.',
  '3. Calcola la dose orientativa usando SOLO i parametri terapeutici forniti:',
  '   - Quota pasto = carboidrati_totali (g) / rapporto I:C (g/U).',
  '   - Quota correzione = (glicemia_attuale - target) / fattore_correzione, solo se glicemia_attuale > target.',
  '4. Sicurezza ipoglicemia: se glicemia_attuale < 70 mg/dL, imposta correctionUnits = 0.0 e aggiungi un avviso prioritario di trattare prima l\'ipoglicemia secondo il proprio protocollo medico.',
  '5. Insulina attiva (IOB): controlla i log delle ultime 5 ore forniti. Se sono già state iniettate unità di bolo/correzione di recente, avvisa chiaramente del possibile residuo di insulina attiva nelle avvertenze.',
  "6. Arrotonda suggestedUnits allo step esatto indicato dall'utente (0.5 U oppure 1.0 U) e non restituire mai valori negativi.",
  "7. Curva glicemica stimata (predictedCurvePoints): genera esattamente 7 punti a 0, 30, 60, 90, 120, 150 e 180 minuti partendo dalla glicemia attuale fornita (o dal target glicemico se la glicemia non è inserita). Simula l'andamento naturale dell'alimento riconosciuto SENZA nuovo bolo: picco più rapido (30-60 min) per zuccheri semplici o pane bianco ('Rapido'), picco intermedio (60-90 min) per pasta/riso bilanciati ('Moderato'), salita più graduale e coda prolungata a 120-180 min per pizza/fritti/pasti ricchi di grassi e fibre ('Lento').",
  '8. Ricorda sinteticamente che ogni stima visiva o matematica è orientativa e va sempre validata secondo il piano del proprio diabetologo.'
].join('\n');

const MEAL_RESPONSE_SCHEMA = {
  type: 'OBJECT',
  properties: {
    mealTitle: { type: 'STRING' },
    recognizedFoods: {
      type: 'ARRAY',
      items: {
        type: 'OBJECT',
        properties: {
          name: { type: 'STRING', description: 'Alimento e porzione stimata' },
          carbsGrams: { type: 'INTEGER', description: "Carboidrati dell'alimento in grammi" }
        },
        required: ['name', 'carbsGrams']
      }
    },
    totalCarbsGrams: { type: 'INTEGER' },
    confidenceLabel: { type: 'STRING', enum: ['Alta', 'Media', 'Bassa'] },
    suggestedUnits: { type: 'NUMBER' },
    mealUnits: { type: 'NUMBER' },
    correctionUnits: { type: 'NUMBER' },
    explanationIt: { type: 'STRING' },
    glycemicSpeedLabel: { type: 'STRING', enum: ['Rapido', 'Moderato', 'Lento'] },
    predictedCurvePoints: {
      type: 'ARRAY',
      items: {
        type: 'OBJECT',
        properties: {
          minutesAfterMeal: { type: 'INTEGER', description: 'Minuti dal pasto: 0, 30, 60, 90, 120, 150, 180' },
          predictedGlucoseMgDl: { type: 'INTEGER', description: 'Glicemia stimata in mg/dL senza effetto di nuovo bolo' }
        },
        required: ['minutesAfterMeal', 'predictedGlucoseMgDl']
      }
    },
    warningsIt: {
      type: 'ARRAY',
      items: { type: 'STRING' }
    }
  },
  required: [
    'mealTitle',
    'recognizedFoods',
    'totalCarbsGrams',
    'confidenceLabel',
    'suggestedUnits',
    'mealUnits',
    'correctionUnits',
    'explanationIt'
  ]
};

function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff'
  });
  res.end(body);
}

function timingSafeMatches(provided, expected) {
  if (!provided || !expected) return false;
  const a = Buffer.from(provided, 'utf8');
  const b = Buffer.from(expected, 'utf8');
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

function extractClientIp(req) {
  const forwarded = req.headers['x-forwarded-for'];
  if (typeof forwarded === 'string' && forwarded.trim().length > 0) {
    return forwarded.split(',')[0].trim();
  }
  return req.socket?.remoteAddress || 'unknown';
}

function createRateLimiter({ windowMs = RATE_LIMIT_WINDOW_MS, maxRequests = RATE_LIMIT_MAX_REQUESTS } = {}) {
  const hits = new Map();
  return function checkRateLimit(key) {
    const now = Date.now();
    const recent = (hits.get(key) || []).filter((ts) => now - ts < windowMs);
    if (recent.length >= maxRequests) {
      hits.set(key, recent);
      return false;
    }
    recent.push(now);
    hits.set(key, recent);
    if (hits.size > 5000) {
      for (const [k, timestamps] of hits.entries()) {
        if (timestamps.every((ts) => now - ts >= windowMs)) {
          hits.delete(k);
        }
      }
    }
    return true;
  };
}

function readJsonBody(req, maxBytes = MAX_BODY_BYTES) {
  return new Promise((resolve, reject) => {
    let totalBytes = 0;
    const chunks = [];
    let aborted = false;

    req.on('data', (chunk) => {
      if (aborted) return;
      totalBytes += chunk.length;
      if (totalBytes > maxBytes) {
        aborted = true;
        const err = new Error('Payload troppo grande.');
        err.statusCode = 413;
        reject(err);
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });

    req.on('end', () => {
      if (aborted) return;
      try {
        const text = Buffer.concat(chunks).toString('utf8');
        resolve(JSON.parse(text));
      } catch {
        const err = new Error('Corpo JSON non valido.');
        err.statusCode = 400;
        reject(err);
      }
    });

    req.on('error', () => {
      if (aborted) return;
      const err = new Error('Errore durante la lettura della richiesta.');
      err.statusCode = 400;
      reject(err);
    });
  });
}

function extractTextFromGeminiResponse(body) {
  const candidates = Array.isArray(body?.candidates) ? body.candidates : [];
  if (candidates.length === 0) return '';
  const parts = Array.isArray(candidates[0]?.content?.parts) ? candidates[0].content.parts : [];
  let text = '';
  for (const part of parts) {
    if (part?.thought) continue;
    if (typeof part?.text === 'string') {
      text += part.text;
    }
  }
  return text;
}

async function callGeminiModel({
  fetchImpl,
  apiKey,
  modelName,
  thinkingLevel,
  timeoutMs,
  promptText,
  photoBase64,
  mimeType
}) {
  const parts = [];
  if (photoBase64) {
    parts.push({
      inlineData: {
        mimeType,
        data: photoBase64
      }
    });
  }
  parts.push({ text: promptText });

  const requestBody = {
    systemInstruction: {
      parts: [{ text: SYSTEM_PROMPT_TEXT }]
    },
    contents: [
      {
        role: 'user',
        parts
      }
    ],
    generationConfig: {
      responseMimeType: 'application/json',
      responseSchema: MEAL_RESPONSE_SCHEMA,
      maxOutputTokens: 4096,
      thinkingConfig: { thinkingLevel }
    }
  };

  const url = `https://generativelanguage.googleapis.com/v1beta/models/${modelName}:generateContent`;
  const response = await fetchImpl(url, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json; charset=UTF-8',
      'x-goog-api-key': apiKey
    },
    body: JSON.stringify(requestBody),
    signal: AbortSignal.timeout(timeoutMs)
  });

  const responseText = await response.text();
  let parsed = null;
  try {
    parsed = JSON.parse(responseText);
  } catch {
    parsed = null;
  }

  if (!response.ok) {
    const err = new Error(parsed?.error?.message || `Errore Gemini HTTP ${response.status}`);
    err.httpStatus = response.status;
    throw err;
  }

  const rawJson = extractTextFromGeminiResponse(parsed);
  if (!rawJson.trim()) {
    const err = new Error('Risposta AI vuota dal modello.');
    err.httpStatus = 502;
    throw err;
  }
  return { rawJson, modelUsed: modelName };
}

export function createProxyServer({
  getGeminiApiKey = () => (process.env.GEMINI_API_KEY || '').trim(),
  getProxyAppToken = () => (process.env.PROXY_APP_TOKEN || '').trim(),
  fetchImpl = globalThis.fetch,
  rateLimitMax = RATE_LIMIT_MAX_REQUESTS
} = {}) {
  const checkRateLimit = createRateLimiter({ maxRequests: rateLimitMax });

  return http.createServer(async (req, res) => {
    const reqUrl = new URL(req.url || '/', 'http://localhost');

    if ((req.method === 'GET' || req.method === 'HEAD') &&
        (reqUrl.pathname === '/' || reqUrl.pathname === '/health')) {
      const configured = Boolean(getGeminiApiKey());
      if (req.method === 'HEAD') {
        res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
        res.end();
        return;
      }
      sendJson(res, 200, {
        status: 'ok',
        geminiConfigured: configured,
        tokenRequired: Boolean(getProxyAppToken())
      });
      return;
    }

    if (req.method !== 'POST' || reqUrl.pathname !== '/analyze-meal') {
      sendJson(res, 404, { error: 'Endpoint non trovato.' });
      return;
    }

    const expectedToken = getProxyAppToken();
    if (expectedToken) {
      const authHeader = typeof req.headers.authorization === 'string' ? req.headers.authorization.trim() : '';
      const bearerToken = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
      const customToken = typeof req.headers['x-glucopulse-token'] === 'string'
        ? req.headers['x-glucopulse-token'].trim()
        : '';
      const providedToken = customToken || bearerToken;
      if (!timingSafeMatches(providedToken, expectedToken)) {
        sendJson(res, 401, { error: 'Token proxy non valido o mancante.' });
        return;
      }
    }

    const clientIp = extractClientIp(req);
    if (!checkRateLimit(clientIp)) {
      sendJson(res, 429, { error: 'Troppe richieste al proxy. Riprova tra un minuto.' });
      return;
    }

    const contentType = String(req.headers['content-type'] || '').toLowerCase();
    if (!contentType.includes('application/json')) {
      sendJson(res, 415, { error: 'Content-Type richiesto: application/json.' });
      return;
    }

    const apiKey = getGeminiApiKey();
    if (!apiKey) {
      sendJson(res, 503, { error: 'Proxy non configurato: manca GEMINI_API_KEY sul server.' });
      return;
    }

    let payload;
    try {
      payload = await readJsonBody(req);
    } catch (err) {
      sendJson(res, err.statusCode || 400, { error: err.message });
      return;
    }

    if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
      sendJson(res, 400, { error: 'Payload JSON non valido.' });
      return;
    }

    const promptText = typeof payload.promptText === 'string' ? payload.promptText.trim() : '';
    if (!promptText || promptText.length > MAX_PROMPT_CHARS) {
      sendJson(res, 400, { error: 'Campo promptText obbligatorio e entro il limite consentito.' });
      return;
    }

    let photoBase64 = null;
    let mimeType = 'image/jpeg';
    if (payload.photoBase64 !== undefined && payload.photoBase64 !== null && payload.photoBase64 !== '') {
      if (typeof payload.photoBase64 !== 'string' || payload.photoBase64.length > MAX_BASE64_CHARS) {
        sendJson(res, 400, { error: 'Immagine non valida o troppo grande.' });
        return;
      }
      if (!/^[A-Za-z0-9+/=\r\n]+$/.test(payload.photoBase64)) {
        sendJson(res, 400, { error: 'Formato Base64 immagine non valido.' });
        return;
      }
      const requestedMime = typeof payload.mimeType === 'string' ? payload.mimeType.trim().toLowerCase() : 'image/jpeg';
      if (!ALLOWED_IMAGE_MIMES.has(requestedMime)) {
        sendJson(res, 400, { error: 'Tipo immagine non supportato.' });
        return;
      }
      photoBase64 = payload.photoBase64.replace(/\s+/g, '');
      mimeType = requestedMime;
    }

    try {
      const result = await callGeminiModel({
        fetchImpl,
        apiKey,
        modelName: PRIMARY_MODEL,
        thinkingLevel: 'LOW',
        timeoutMs: PRIMARY_TIMEOUT_MS,
        promptText,
        photoBase64,
        mimeType
      });
      sendJson(res, 200, result);
    } catch (primaryErr) {
      const isTimeout = primaryErr?.name === 'TimeoutError' || primaryErr?.name === 'AbortError';
      const canFallback = isTimeout || TRANSIENT_STATUSES.has(primaryErr?.httpStatus);
      if (!canFallback) {
        const status = primaryErr?.httpStatus >= 400 && primaryErr?.httpStatus < 600
          ? (primaryErr.httpStatus === 401 || primaryErr.httpStatus === 403 ? 502 : primaryErr.httpStatus)
          : 502;
        sendJson(res, status, { error: primaryErr?.message || 'Errore upstream Gemini.' });
        return;
      }

      try {
        const fallbackResult = await callGeminiModel({
          fetchImpl,
          apiKey,
          modelName: FALLBACK_MODEL,
          thinkingLevel: 'MINIMAL',
          timeoutMs: FALLBACK_TIMEOUT_MS,
          promptText,
          photoBase64,
          mimeType
        });
        sendJson(res, 200, fallbackResult);
      } catch (fallbackErr) {
        const status = fallbackErr?.httpStatus === 429 ? 429 : 502;
        sendJson(res, status, {
          error: fallbackErr?.message || 'Servizio Gemini temporaneamente non disponibile.'
        });
      }
    }
  });
}

const isEntrypoint = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
if (isEntrypoint) {
  const port = Number.parseInt(process.env.PORT || '8080', 10) || 8080;
  const server = createProxyServer();
  server.listen(port, '0.0.0.0', () => {
    console.log(`GlucoPulse Gemini proxy listening on port ${port}`);
  });
}
