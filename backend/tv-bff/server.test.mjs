import test from 'node:test';
import assert from 'node:assert/strict';
import { ApiError, normalizeItem, validAuthorization } from './server.mjs';

test('search result normalization uses LibreTV protocol names', () => {
  assert.deepEqual(normalizeItem({ vodId: '12', name: 'Demo', pic: 'https://img.invalid/a.jpg',
    sourceKey: 'test', sourceName: 'Test' }), {
    id: '12', title: 'Demo', poster: 'https://img.invalid/a.jpg',
    year: '', category: '', rating: '', sourceKey: 'test', sourceName: 'Test'
  });
});
test('poster normalization rejects non-http(s), credentialed and relative values but keeps LAN HTTP', () => {
  for (const bad of ['file:///etc/passwd', 'content://media/1', 'javascript:alert(1)', 'intent://x',
    '//cdn.example.test/p.jpg', 'https://user:secret@cdn.example.test/p.jpg', 'not a url', '']) {
    assert.equal(normalizeItem({ name: 'Demo', pic: bad }).poster, '', bad);
  }
  assert.equal(normalizeItem({ name: 'Demo', pic: 'http://192.168.1.20:8080/poster.jpg' }).poster,
    'http://192.168.1.20:8080/poster.jpg');
  assert.equal(normalizeItem({ name: 'Demo', cover: 'https://cdn.example.test/poster.jpg' }).poster,
    'https://cdn.example.test/poster.jpg');
});
test('bearer helper compares fixed-length digests and rejects wrong or missing headers', () => {
  assert.equal(validAuthorization('Bearer correct-token-value', 'correct-token-value'), true);
  assert.equal(validAuthorization('Bearer wrong-token-value', 'correct-token-value'), false);
  assert.equal(validAuthorization('Bearer correct-token-value-extra', 'correct-token-value'), false);
  assert.equal(validAuthorization('correct-token-value', 'correct-token-value'), false);
  assert.equal(validAuthorization(undefined, 'correct-token-value'), false);
});
test('error retains status', () => {
  const e = new ApiError('bad request', 400);
  assert.equal(e.status, 400);
});
