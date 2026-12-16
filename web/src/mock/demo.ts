import type { History, HistoryRange, Snapshot } from '../lib/model';

/**
 * Generated demo data for development and previews while no server is reachable. The shapes
 * match the server's /snapshot and /history; the values are made up but plausible.
 */

const HOURS: Record<HistoryRange, number> = { '6h': 6, '24h': 24, '7d': 168 };

/** Made-up production by type, MW, at time t (epoch seconds). */
function production(key: string, t: number): number {
  const h = t / 3600;
  const hourOfDay = (((h + 2) % 24) + 24) % 24; // Finnish winter time
  switch (key) {
    case 'prod.nuclear': return 4350 + 20 * Math.sin(h / 2);
    case 'prod.wind': return Math.max(150, 2600 + 1800 * Math.sin(h / 9) + 300 * Math.sin(h / 1.7));
    case 'prod.hydro': return 1500 + 500 * Math.sin(((hourOfDay - 6) / 24) * 2 * Math.PI - Math.PI / 2) + 100 * Math.sin(h);
    case 'prod.districtHeating': return 1250 + 150 * Math.sin(h / 6);
    case 'prod.industrial': return 820 + 40 * Math.sin(h / 4);
    case 'prod.reserveAndSmall': return 90 + 15 * Math.sin(h / 3);
    case 'prod.peakLoad': return 0;
    case 'fc.solar': return hourOfDay < 9 || hourOfDay > 15 ? 0 : 60 * Math.sin(((hourOfDay - 9) / 6) * Math.PI);
    default: return 0;
  }
}

const PRODUCTION_KEYS = ['prod.nuclear', 'prod.wind', 'prod.hydro', 'prod.districtHeating', 'prod.industrial', 'prod.reserveAndSmall', 'prod.peakLoad', 'fc.solar'];
const MAINLAND = ['flow.SE1', 'flow.SE3', 'flow.EE', 'flow.NO', 'flow.RU'];

function totalProduction(t: number): number {
  return PRODUCTION_KEYS.reduce((sum, k) => sum + production(k, t), 0);
}

/** Any demo series at time t: flows, production types, totals. */
function value(key: string, t: number): number {
  if (key.startsWith('flow.')) return flow(key, t);
  if (key === 'sys.production') return totalProduction(t);
  // Consumption = production + net import (minus the export sum).
  if (key === 'sys.consumption') return totalProduction(t) - MAINLAND.reduce((s, k) => s + flow(k, t), 0);
  return production(key, t);
}

/** A smooth made-up flow for a border at time t (epoch seconds). */
function flow(key: string, t: number): number {
  const h = t / 3600;
  switch (key) {
    case 'flow.SE1': return -900 + 600 * Math.sin(h / 5) + 150 * Math.sin(h / 1.3);
    case 'flow.SE3': return -700 + 500 * Math.sin(h / 7 + 1) + 80 * Math.sin(h / 0.9);
    case 'flow.EE': return 650 + 350 * Math.sin(h / 6 + 2) + 60 * Math.sin(h / 1.1);
    case 'flow.NO': return 20 + 40 * Math.sin(h / 4);
    case 'flow.AX_SE': return -40 + 30 * Math.sin(h / 3);
    case 'flow.RU': return 0;
    default: return 0;
  }
}

const iso = (s: number) => new Date(s * 1000).toISOString().replace('.000Z', 'Z');

/** Start of the latest 3-minute period that has been published (one period behind now). */
function latestPeriod(now: Date): number {
  const s = Math.floor(now.getTime() / 1000);
  return s - (s % 180) - 180;
}

export function demoSnapshot(now: Date): Snapshot {
  const t = latestPeriod(now);
  const cap = (s: number) => s - (s % 900);
  const border = (code: string, link: string, caps?: [number, number]) => ({
    link,
    mw: Math.round(flow(`flow.${code}`, t)),
    t: iso(t),
    ...(caps ? { exportCapMw: caps[0], importCapMw: caps[1], capT: iso(cap(t)) } : {}),
  });
  const solarT = t - (t % 900);
  const prod = (key: string, series: string, at = t) => ({ mw: Math.round(production(series, at)), t: iso(at) });
  return {
    time: iso(t),
    generatedAt: now.toISOString(),
    gridState: 'normal',
    consumptionMw: Math.round(value('sys.consumption', t)),
    productionMw: Math.round(value('sys.production', t)),
    windCapacityMw: 9800,
    timestamps: { gridState: iso(t), consumptionMw: iso(t), productionMw: iso(t) },
    production: {
      nuclear: prod('nuclear', 'prod.nuclear'),
      wind: prod('wind', 'prod.wind'),
      hydro: prod('hydro', 'prod.hydro'),
      districtHeating: prod('districtHeating', 'prod.districtHeating'),
      industrial: prod('industrial', 'prod.industrial'),
      reserveAndSmall: prod('reserveAndSmall', 'prod.reserveAndSmall'),
      peakLoad: prod('peakLoad', 'prod.peakLoad'),
      solar: { ...prod('solar', 'fc.solar', solarT), estimate: true },
    },
    borders: {
      SE1: border('SE1', 'AC', [1500, 2000]),
      SE3: border('SE3', 'DC', [1200, 1200]),
      EE: border('EE', 'DC', [1016, 1016]),
      NO: border('NO', 'AC'),
      AX_SE: border('AX_SE', 'AC'),
      RU: border('RU', 'none'),
    },
    source: 'Fingrid (CC BY 4.0)',
    serverStatus: { status: 'ok', fingrid: { state: 'ok', staleDatasets: 0 }, entsoe: { state: 'not_configured' } },
  };
}

export function demoHistory(keys: string[], range: HistoryRange, now: Date): History {
  const end = latestPeriod(now);
  const start = end - HOURS[range] * 3600;
  const step = range === '7d' ? 900 : 180;
  const series: History['series'] = {};
  for (const key of keys) {
    const t: number[] = [];
    const v: number[] = [];
    // Solar is a 15-minute forecast that reaches into the future, as on the server.
    const forecast = key === 'fc.solar';
    const st = forecast ? Math.max(step, 900) : step;
    const last = forecast ? end + 48 * 3600 : end;
    for (let s = start - (start % st); s <= last; s += st) {
      t.push(s);
      v.push(Math.round(value(key, s)));
    }
    series[key] = { key, unit: 'MW', kind: forecast ? 'forecast' : 'measured', t, v };
  }
  return { from: iso(start), to: iso(end), resolution: range === '7d' ? '15m' : 'full', series };
}
