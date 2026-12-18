import test from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { once } from 'node:events';

async function serve(handler) {
  const server = createServer(handler);
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  return { server, base: 'http://127.0.0.1:' + server.address().port };
}

function json(res, code, payload) {
  res.writeHead(code, { 'content-type': 'application/json' });
  res.end(JSON.stringify(payload));
}

test('authenticated optional metadata lookup supplies correct matched backdrop', async t => {
  const tmdb = await serve((req, res) => {
    assert.match(req.url, /search\/movie/);
    assert.equal(req.headers.authorization, 'Bearer mocked-tmdb-access-token');
    res.writeHead(200, { 'content-type': 'application/json' });
    res.end(JSON.stringify({ results: [
      { id: 1, title: 'Sample', release_date: '1998-03-01', backdrop_path: '/old.jpg' },
      { id: 2, title: 'Sample', release_date: '2025-03-01',
        backdrop_path: '/new.jpg', poster_path: '/poster.jpg', overview: 'Overview' }
    ] }));
  });
  t.after(() => tmdb.server.close());

  process.env.LIBRETV_URL = 'http://127.0.0.1:8788';
  process.env.BFF_ACCESS_TOKEN = 'metadata-test-long-bearer-key';
  process.env.TMDB_READ_ACCESS_TOKEN = 'mocked-tmdb-access-token';
  process.env.TMDB_API_URL = tmdb.base;
  const { createApp } = await import('./server.mjs?metadataIntegration');
  const api = createApp();
  api.listen(0, '127.0.0.1');
  await once(api, 'listening');
  t.after(() => api.close());

  const base = 'http://127.0.0.1:' + api.address().port;
  const unauthorized = await fetch(base + '/v1/metadata?title=Sample&year=2025');
  assert.equal(unauthorized.status, 401);
  const headers = { Authorization: 'Bearer metadata-test-long-bearer-key' };
  const ok = await fetch(base + '/v1/metadata?title=Sample&year=2025&type=movie', { headers });
  assert.equal(ok.status, 200);
  const result = await ok.json();
  assert.equal(result.status, 'matched');
  assert.equal(result.item.providerId, 2);
  assert.equal(result.item.backdrop, 'https://image.tmdb.org/t/p/w1280/new.jpg');

  const ambiguous = await fetch(base + '/v1/metadata?title=Sample&type=movie', { headers });
  assert.equal((await ambiguous.json()).status, 'unmatched');
  const malformed = await fetch(base + '/v1/metadata?title=Sample&year=2o25', { headers });
  assert.equal(malformed.status, 400);
});

test('oversized, excessive-result and non-OK metadata responses fail closed with bounded generic 502', { timeout: 5000 }, async t => {
  let mode = 'oversized';
  const tmdb = await serve((req, res) => {
    if (mode === 'oversized') {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ results: [{
        id: 1, title: 'Oversized Sample', release_date: '2025-01-01',
        overview: 'a'.repeat(1024 * 1024 + 1024)
      }] }));
      return;
    }
    if (mode === 'many') {
      json(res, 200, { results: Array.from({ length: 1001 }, (_, index) => ({
        id: index + 1, title: 'Many Sample', release_date: '2025-01-01'
      })) });
      return;
    }
    res.writeHead(500, { 'content-type': 'application/json' });
    res.write('{');
  });
  t.after(() => { tmdb.server.closeAllConnections(); tmdb.server.close(); });

  process.env.LIBRETV_URL = 'http://127.0.0.1:8788';
  process.env.BFF_ACCESS_TOKEN = 'metadata-test-long-bearer-key';
  process.env.TMDB_READ_ACCESS_TOKEN = 'mocked-tmdb-access-token';
  process.env.TMDB_API_URL = tmdb.base;
  delete process.env.BFF_RATE_LIMIT_MAX;
  delete process.env.BFF_MAX_IN_FLIGHT;
  const { createApp } = await import('./server.mjs?metadataOversized');
  const api = createApp();
  api.listen(0, '127.0.0.1');
  await once(api, 'listening');
  t.after(() => { api.closeAllConnections(); api.close(); });
  const base = 'http://127.0.0.1:' + api.address().port;
  const headers = { Authorization: 'Bearer metadata-test-long-bearer-key' };

  for (const [nextMode, title] of [['oversized', 'Oversized Sample'], ['many', 'Many Sample'], ['error', 'Error Sample']]) {
    mode = nextMode;
    const response = await fetch(base + '/v1/metadata?title=' + encodeURIComponent(title) + '&year=2025&type=movie', { headers });
    assert.equal(response.status, 502, nextMode);
    assert.deepEqual(await response.json(), { error: 'Upstream service unavailable' });
  }
});
