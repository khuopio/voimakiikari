import type { EventList, History, HistoryRange, OutageList, Snapshot } from './model';
import { borders, flowKey } from './registry';

/**
 * The cache server is reached on the same origin under /api (Caddy strips the prefix), so the
 * browser needs no CORS and never sees an API key. VITE_API_BASE overrides it for other setups.
 * A build with VITE_DATA=mock uses generated demo data and makes no requests.
 */
const BASE = (import.meta.env.VITE_API_BASE as string | undefined) ?? './api';
export const DEMO = import.meta.env.VITE_DATA === 'mock';

/**
 * The server is being updated or restarted: Caddy answers 503 with {"maintenance":true}
 * while the cache server is down, or while the manual maintenance switch is on.
 */
export class MaintenanceError extends Error {
  constructor() {
    super('Server maintenance');
    this.name = 'MaintenanceError';
  }
}

/** True for Caddy's "being updated" answer (see server/Caddyfile). */
export async function isMaintenanceResponse(res: Response): Promise<boolean> {
  if (res.status !== 503) return false;
  try {
    const body = (await res.json()) as { maintenance?: unknown };
    return body?.maintenance === true;
  } catch {
    return false;
  }
}

/** The tab a history request is for; the server counts tab loads for the usage page. */
export type View = 'status' | 'transfers' | 'production' | 'system' | 'market' | 'control';

/**
 * Every request says it comes from the web app, and a history request names its tab, so the
 * server can count use without cookies (see server/…/Usage.kt). Nothing else is sent.
 */
export function apiHeaders(view?: View): Record<string, string> {
  const h: Record<string, string> = { Accept: 'application/json', 'X-Voimakiikari-Client': 'web' };
  if (view) h['X-Voimakiikari-View'] = view;
  return h;
}

async function getJson<T>(path: string, signal?: AbortSignal, view?: View): Promise<T> {
  const res = await fetch(`${BASE}${path}`, { signal, headers: apiHeaders(view) });
  if (await isMaintenanceResponse(res)) throw new MaintenanceError();
  if (!res.ok) throw new Error(`HTTP ${res.status} for ${path}`);
  return (await res.json()) as T;
}

export async function fetchSnapshot(signal?: AbortSignal): Promise<Snapshot> {
  if (DEMO) return (await import('../mock/demo')).demoSnapshot(new Date());
  return getJson<Snapshot>('/snapshot', signal);
}

export const TRANSFER_KEYS = borders.map((b) => flowKey(b.code));

/** The last 7 days as every stored reading, not 15-minute averages, for at most 10 series. */
export async function fetchFullWeek(keys: string[]): Promise<History> {
  if (DEMO) return (await import('../mock/demo')).demoHistory(keys, '7d', new Date(), true);
  return getJson<History>(`/history?${new URLSearchParams({ series: keys.join(','), range: '7d', resolution: 'full' })}`);
}

/** [view] names the tab, for usage counts; leave it out for a second load in the same tab. */
export async function fetchHistory(keys: string[], range: HistoryRange, view?: View, signal?: AbortSignal): Promise<History> {
  if (DEMO) return (await import('../mock/demo')).demoHistory(keys, range, new Date());
  const q = new URLSearchParams({ series: keys.join(','), range });
  return getJson<History>(`/history?${q}`, signal, view);
}

/** Outages in force now and starting within [days] days (the server allows 1–30). */
export async function fetchOutages(days = 7, signal?: AbortSignal): Promise<OutageList> {
  if (DEMO) return (await import('../mock/demo')).demoOutages(new Date());
  return getJson<OutageList>(`/outages?days=${days}`, signal);
}

/** Frequency events that began in the last [days] days, newest first. */
export async function fetchEvents(days = 7, signal?: AbortSignal): Promise<EventList> {
  if (DEMO) return (await import('../mock/demo')).demoEvents(new Date());
  return getJson<EventList>(`/events?days=${days}`, signal);
}
