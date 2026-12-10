/** Same-origin session client. Request fresh CSRF evidence before every state change. */
'use strict';

function apiPath(path) {
  if (typeof path !== 'string' || !path.startsWith('/api/') || /[\\\x00-\x20\x7f]/.test(path))
    throw new Error('Expected a same-origin API path');
  const parsed = new URL(path, 'http://dashboard.invalid');
  if (!parsed.pathname.startsWith('/api/') || parsed.hash)
    throw new Error('Expected a same-origin API path');
  return parsed.pathname + parsed.search;
}

function checked(response) {
  if (!response.ok) {
    const error = new Error(`HTTP ${response.status}`);
    error.status = response.status;
    throw error;
  }
  return response;
}

export async function apiFetch(path, options = {}) {
  path = apiPath(path);
  const method = (options.method ?? 'GET').toUpperCase();
  const headers = new Headers(options.headers);
  headers.set('Accept', 'application/json');
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    const evidence = checked(await fetch('/api/session/csrf', {
      credentials: 'same-origin', redirect: 'error', headers: { Accept: 'application/json' },
    }));
    const csrf = await evidence.json();
    if (csrf.headerName !== 'X-CSRF-TOKEN' || typeof csrf.token !== 'string' || !csrf.token)
      throw new Error('Invalid CSRF evidence');
    headers.set(csrf.headerName, csrf.token);
  }
  const response = checked(await fetch(path, {
    ...options, method, headers, credentials: 'same-origin', redirect: 'error',
  }));
  return response.status === 204 ? null : response.json();
}

export function fetchSession() { return apiFetch('/api/session'); }
export function fetchCompatibility() { return apiFetch('/api/plugins/compatibility'); }
export function fetchSources() { return apiFetch('/api/metrics/sources'); }
export function fetchSamples(sourceId) { return apiFetch(`/api/metrics/samples/${encodeURIComponent(sourceId)}`); }
export function fetchDiagnostics() { return apiFetch('/api/diagnostics/export'); }

export function openStream(sourceId, onSamples) {
  const stream = new EventSource(`/api/sse/stream/${encodeURIComponent(sourceId)}`);
  stream.addEventListener('samples', event => {
    try { onSamples(JSON.parse(event.data)); }
    catch { stream.close(); }
  });
  stream.onerror = () => stream.close();
  return stream;
}
