import type { History, HistoryRange, Snapshot } from '../lib/model';

/**
 * Generated demo data for development and previews while no server is reachable. The shapes
 * match the server's /snapshot and /history; the values are made up but plausible.
 */

const HOURS: Record<HistoryRange, number> = { '6h': 6, '24h': 24, '7d': 168 };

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
  return {
    time: iso(t),
    generatedAt: now.toISOString(),
    gridState: 'normal',
    consumptionMw: 10850,
    productionMw: 9900,
    netImportMw: 950,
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
    for (let s = start - (start % step); s <= end; s += step) {
      t.push(s);
      v.push(Math.round(flow(key, s)));
    }
    series[key] = { key, unit: 'MW', kind: 'measured', t, v };
  }
  return { from: iso(start), to: iso(end), resolution: range === '7d' ? '15m' : 'full', series };
}
