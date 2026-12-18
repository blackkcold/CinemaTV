import test from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { once } from 'node:events';

const TOKEN = 'limits-test-long-bearer-key';

function json(res, code, payload, headers = {}) {
  res.writeHead(code, { 'content-type': 'application/json', ...headers });
  res.end(JSON.stringify(payload));
}

async function serve(handler) {
  const server = createServer(handler);
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  return { server, base: `http://127.0.0.1:${server.address().port}` };
}

function configureEnv(extra = {}) {
  for (const key of ['BFF_LEGACY_ROUTES_ENABLED', 'BFF_RATE_LIMIT_MAX', 'BFF_RATE_LIMIT_WINDOW_MS',
    'BFF_MAX_IN_FLIGHT', 'BFF_HOST', 'TMDB_READ_ACCESS_TOKEN', 'TMDB_API_URL']) delete process.env[key];
  Object.assign(process.env, {
    LIBRETV_URL: 'http://127.0.0.1:1',
    LIBRETV_PASSWORD: '',
    BFF_ACCESS_TOKEN: TOKEN,
    ...extra
  });
}

async function startApp(name) {
  const { createApp } = await import(`./server.mjs?limits=${name}`);
  const server = createApp();
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  return server;
}

function request(base, path, init = {}) {
  return fetch(base + path, {
    ...init,
    headers: { authorization: 'Bearer ' + TOKEN, ...init.headers }
  });
}

test('fixed-window rate limit returns 429 per remote address and exempts /healthz', async t => {
  const upstream = await serve((req, res) => {
    if (req.url === '/api/status') return json(res, 200, {
      version: 'test-1', passwordRequired: false, defaultSources: [], defaultLiveSources: []
    });
    json(res, 404, {});
  });
  t.after(() => { upstream.server.closeAllConnections(); upstream.server.close(); });
  configureEnv({ LIBRETV_URL: upstream.base, BFF_RATE_LIMIT_MAX: '2', BFF_RATE_LIMIT_WINDOW_MS: '60000' });
  const server = await startApp('ratelimit');
  t.after(() => { server.closeAllConnections(); server.close(); });
  const base = `http://127.0.0.1:${server.address().port}`;

  for (let i = 0; i < 3; i++) {
    const response = await fetch(base + '/healthz');
    assert.equal(response.status, 200);
  }

  assert.equal((await request(base, '/v1/status')).status, 200);
  assert.equal((await request(base, '/v1/status')).status, 200);
  const limited = await request(base, '/v1/status');
  assert.equal(limited.status, 429);
  assert.equal(limited.headers.get('retry-after') !== null, true);
  assert.deepEqual(await limited.json(), { error: 'Too many requests' });
  assert.equal((await fetch(base + '/healthz')).status, 200);
});

test('global in-flight cap returns 503 while one upstream request is pending', async t => {
  let release;
  const gate = new Promise(resolve => { release = resolve; });
  let markStarted;
  const started = new Promise(resolve => { markStarted = resolve; });
  const upstream = await serve(async (req, res) => {
    markStarted();
    await gate;
    if (req.url === '/api/status') return json(res, 200, {
      version: 'test-1', passwordRequired: false, defaultSources: [], defaultLiveSources: []
    });
    json(res, 404, {});
  });
  t.after(() => { upstream.server.closeAllConnections(); upstream.server.close(); });
  configureEnv({ LIBRETV_URL: upstream.base, BFF_MAX_IN_FLIGHT: '1', BFF_RATE_LIMIT_MAX: '100' });
  const server = await startApp('concurrency');
  t.after(() => { server.closeAllConnections(); server.close(); });
  const base = `http://127.0.0.1:${server.address().port}`;

  const firstPromise = request(base, '/v1/status');
  await started;
  const busy = await request(base, '/v1/status');
  assert.equal(busy.status, 503);
  assert.deepEqual(await busy.json(), { error: 'Service busy' });
  release();
  const first = await firstPromise;
  assert.equal(first.status, 200);
  assert.equal((await request(base, '/v1/status')).status, 200);
});

test('oversized or malformed upstream JSON fails closed with a bounded generic 502', async t => {
  let mode = 'oversized';
  const upstream = await serve((req, res) => {
    if (req.url !== '/api/status') return json(res, 404, {});
    res.writeHead(200, { 'content-type': 'application/json' });
    if (mode === 'oversized') {
      res.end(JSON.stringify({ version: 'x', pad: 'a'.repeat(4 * 1024 * 1024 + 1024) }));
    } else {
      res.end('{not json');
    }
  });
  t.after(() => { upstream.server.closeAllConnections(); upstream.server.close(); });
  configureEnv({ LIBRETV_URL: upstream.base, BFF_RATE_LIMIT_MAX: '100' });
  const server = await startApp('boundedupstream');
  t.after(() => { server.closeAllConnections(); server.close(); });
  const base = `http://127.0.0.1:${server.address().port}`;

  const oversized = await request(base, '/v1/status');
  assert.equal(oversized.status, 502);
  assert.deepEqual(await oversized.json(), { error: 'Upstream service unavailable' });
  mode = 'malformed';
  const malformed = await request(base, '/v1/status');
  assert.equal(malformed.status, 502);
  assert.deepEqual(await malformed.json(), { error: 'Upstream service unavailable' });
});
