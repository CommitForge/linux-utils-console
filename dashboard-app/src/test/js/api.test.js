import { test, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import { apiFetch } from '../../main/resources/static/js/api.js';

const original = globalThis.fetch;
afterEach(() => { globalThis.fetch = original; });
const json = (body, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { 'Content-Type': 'application/json' },
});

test('reads use same-origin session and never request an unnecessary token', async () => {
  const calls = [];
  globalThis.fetch = async (...args) => { calls.push(args); return json({ sources: [] }); };
  assert.deepEqual(await apiFetch('/api/metrics/sources'), { sources: [] });
  assert.equal(calls.length, 1);
  assert.equal(calls[0][1].credentials, 'same-origin');
  assert.equal(calls[0][1].redirect, 'error');
});

test('writes obtain fresh token and override stale caller token', async () => {
  const calls = [];
  globalThis.fetch = async (...args) => {
    calls.push(args);
    return calls.length === 1 ? json({ headerName: 'X-CSRF-TOKEN', token: 'fixture-token' }) : json({ revision: 1 });
  };
  await apiFetch('/api/config/append', { method: 'POST', headers: { 'X-CSRF-TOKEN': 'stale' }, body: '{}' });
  assert.equal(calls[0][0], '/api/session/csrf');
  assert.equal(calls[1][1].headers.get('X-CSRF-TOKEN'), 'fixture-token');
  assert.equal(calls[1][1].credentials, 'same-origin');
});

test('expired session prevents any mutation', async () => {
  let calls = 0;
  globalThis.fetch = async () => { calls++; return json({}, 401); };
  await assert.rejects(apiFetch('/api/config/append', { method: 'POST' }), error => error.status === 401);
  assert.equal(calls, 1);
});

test('external and normalized traversal paths are rejected before network', async () => {
  globalThis.fetch = async () => { assert.fail('No request allowed'); };
  for (const path of ['https://example.invalid/api/x', '//example.invalid/api/x',
    '/api/../login', '/api/%2e%2e/login', '/api/\\example', '/api/x#fragment']) {
    await assert.rejects(apiFetch(path));
  }
});

test('unexpected token headers cannot instruct requests to carry other credentials', async () => {
  let calls = 0;
  globalThis.fetch = async () => { calls++; return json({ headerName: 'Authorization', token: 'fixture' }); };
  await assert.rejects(apiFetch('/api/config/append', { method: 'POST' }), /Invalid CSRF/);
  assert.equal(calls, 1);
});

test('server error contents and paths are not echoed into client errors', async () => {
  globalThis.fetch = async () => json({ error: '/synthetic/private/path' }, 503);
  await assert.rejects(apiFetch('/api/config/history'), error => error.message === 'HTTP 503');
});
