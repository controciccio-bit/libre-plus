import test from 'node:test';
import assert from 'node:assert/strict';
import { createProxyServer } from './server.mjs';

async function withServer(options, fn) {
  const server = createProxyServer(options);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const addr = server.address();
  const baseUrl = `http://127.0.0.1:${addr.port}`;
  try {
    await fn(baseUrl);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
}

test('GET / and GET /health return readiness without exposing secrets', async () => {
  await withServer(
    {
      getGeminiApiKey: () => 'AIzaFakeServerKey123',
      getProxyAppToken: () => 'secret-token'
    },
    async (baseUrl) => {
      const rootRes = await fetch(`${baseUrl}/`);
      assert.equal(rootRes.status, 200);
      assert.deepEqual(await rootRes.json(), {
        status: 'ok',
        geminiConfigured: true,
        tokenRequired: true
      });

      const res = await fetch(`${baseUrl}/health`);
      assert.equal(res.status, 200);
      const body = await res.json();
      assert.deepEqual(body, {
        status: 'ok',
        geminiConfigured: true,
        tokenRequired: true
      });
    }
  );
});

test('POST /analyze-meal enforces PROXY_APP_TOKEN when configured', async () => {
  await withServer(
    {
      getGeminiApiKey: () => 'AIzaFakeServerKey123',
      getProxyAppToken: () => 'top-secret-token',
      fetchImpl: async () => {
        throw new Error('Should not reach upstream');
      }
    },
    async (baseUrl) => {
      const res = await fetch(`${baseUrl}/analyze-meal`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ promptText: 'Pasta 80g' })
      });
      assert.equal(res.status, 401);
    }
  );
});

test('POST /analyze-meal forwards request using server key and falls back on 503', async () => {
  const seenModels = [];
  const fakeFetch = async (url, init) => {
    assert.equal(init.headers['x-goog-api-key'], 'AIzaFakeServerKey123');
    seenModels.push(url);
    if (seenModels.length === 1) {
      return new Response(JSON.stringify({ error: { message: 'Overloaded' } }), { status: 503 });
    }
    return new Response(
      JSON.stringify({
        candidates: [
          {
            content: {
              parts: [{ text: '{"mealTitle":"Pasta al pomodoro","totalCarbsGrams":58}' }]
            }
          }
        ]
      }),
      { status: 200 }
    );
  };

  await withServer(
    {
      getGeminiApiKey: () => 'AIzaFakeServerKey123',
      getProxyAppToken: () => 'app-token-123',
      fetchImpl: fakeFetch
    },
    async (baseUrl) => {
      const res = await fetch(`${baseUrl}/analyze-meal`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'X-GlucoPulse-Token': 'app-token-123'
        },
        body: JSON.stringify({
          promptText: '100g pasta al pomodoro',
          photoBase64: Buffer.from('fakejpeg').toString('base64'),
          mimeType: 'image/jpeg'
        })
      });
      assert.equal(res.status, 200);
      const data = await res.json();
      assert.equal(data.modelUsed, 'gemini-3.5-flash-lite');
      assert.match(data.rawJson, /Pasta al pomodoro/);
      assert.equal(seenModels.length, 2);
    }
  );
});

test('POST /analyze-meal rejects invalid base64 and rate-limits excessive requests', async () => {
  await withServer(
    {
      getGeminiApiKey: () => 'AIzaFakeServerKey123',
      getProxyAppToken: () => '',
      rateLimitMax: 2,
      fetchImpl: async () => new Response('{}', { status: 500 })
    },
    async (baseUrl) => {
      const bad = await fetch(`${baseUrl}/analyze-meal`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ promptText: 'Test', photoBase64: 'not!valid!base64' })
      });
      assert.equal(bad.status, 400);

      const second = await fetch(`${baseUrl}/analyze-meal`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ promptText: '' })
      });
      assert.equal(second.status, 400);

      const third = await fetch(`${baseUrl}/analyze-meal`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ promptText: 'Pasta' })
      });
      assert.equal(third.status, 429);
    }
  );
});
