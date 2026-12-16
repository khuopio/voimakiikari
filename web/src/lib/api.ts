import type { History, HistoryRange, Snapshot } from './model';
import { borders, flowKey } from './registry';

/**
 * The cache server is reached on the same origin under /api (Caddy strips the prefix), so the
 * browser needs no CORS and never sees an API key. VITE_API_BASE overrides it for other setups.
 * A build with VITE_DATA=mock uses generated demo data and makes no requests.
 */
const BASE = (import.meta.env.VITE_API_BASE as string | undefined) ?? './api';
export const DEMO = import.meta.env.VITE_DATA === 'mock';

async function getJson<T>(path: string, signal?: AbortSignal): Promise<T> {
  const res = await fetch(`${BASE}${path}`, { signal, headers: { Accept: 'application/json' } });
  if (!res.ok) throw new Error(`HTTP ${res.status} for ${path}`);
  return (await res.json()) as T;
}

export async function fetchSnapshot(signal?: AbortSignal): Promise<Snapshot> {
  if (DEMO) return (await import('../mock/demo')).demoSnapshot(new Date());
  return getJson<Snapshot>('/snapshot', signal);
}

export const TRANSFER_KEYS = borders.map((b) => flowKey(b.code));

export async function fetchHistory(keys: string[], range: HistoryRange, signal?: AbortSignal): Promise<History> {
  if (DEMO) return (await import('../mock/demo')).demoHistory(keys, range, new Date());
  const q = new URLSearchParams({ series: keys.join(','), range });
  return getJson<History>(`/history?${q}`, signal);
}
