import type { EventList, History, HistoryRange, Outage, OutageList, Snapshot, TransmissionOutage } from '../lib/model';
import { helsinkiMidnight } from '../lib/production';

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
    case 'nuclear.OL1': return 885 + 4 * Math.sin(h / 2);
    case 'nuclear.OL2': return 742 + 3 * Math.sin(h / 3);
    case 'nuclear.OL3': return 1565 + 10 * Math.sin(h / 2);
    case 'nuclear.LO1': return 505 + 2 * Math.sin(h / 4);
    case 'nuclear.LO2': return 498 + 2 * Math.cos(h / 4);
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
const MAINLAND = ['flow.SE1', 'flow.SE3', 'flow.EE', 'flow.NO'];

function totalProduction(t: number): number {
  return PRODUCTION_KEYS.reduce((sum, k) => sum + production(k, t), 0);
}

/** Made-up System and Market series at time t. */
function other(key: string, t: number): number | null {
  const h = t / 3600;
  const hourOfDay = (((h + 2) % 24) + 24) % 24;
  const daily = Math.sin(((hourOfDay - 6) / 24) * 2 * Math.PI - Math.PI / 2); // -1 at night, 1 by day
  switch (key) {
    case 'sys.frequency': return 50 + 0.04 * Math.sin(h * 7) + 0.02 * Math.sin(h * 23);
    case 'sys.kineticEnergy': return 190 + 30 * daily + 8 * Math.sin(h / 2);
    case 'sys.co2Consumed': return 32 + 8 * daily + 3 * Math.sin(h / 3);
    case 'sys.co2Produced': return 26 + 6 * daily + 2 * Math.sin(h / 3);
    case 'sys.boilers': return Math.max(0, 500 - 400 * daily + 100 * Math.sin(h / 2));
    case 'sys.battery': return 80 + 40 * Math.sin(h * 3);
    case 'sys.batteryDischarge': return 70 + 40 * Math.cos(h * 3);
    case 'temp.oulu': return -6 + 3 * daily + Math.sin(h / 5);
    case 'temp.rovaniemi': return -11 + 3 * daily + Math.sin(h / 4);
    case 'reg.upSA': return Math.max(0, 120 * Math.sin(h * 1.3) + 40);
    case 'reg.downSA': return -Math.max(0, 100 * Math.cos(h * 1.1));
    case 'reg.upDA': case 'reg.downDA': return 0;
    case 'fc.consumption': return value('sys.consumption', t) + 120 * Math.sin(h / 2);
    case 'fc.wind': return production('prod.wind', t) + 200 * Math.sin(h / 3);
    case 'price.dayAhead': return dayAhead(t);
    case 'price.imbalance421': return dayAhead(t) + Math.max(0, 40 * Math.sin(h * 2));
    case 'price.imbalance420': return dayAhead(t) - Math.max(0, 35 * Math.cos(h * 2));
    case 'cap.SE1.export': return 1800 + 600 * Math.sin(h / 6);
    case 'cap.SE1.import': return Math.max(0, 400 + 500 * Math.sin(h / 5));
    case 'cap.SE3.export': return 600 + 300 * Math.sin(h / 4);
    case 'cap.SE3.import': return 900 + 200 * Math.cos(h / 4);
    case 'cap.EE.export': return -(500 + 300 * Math.sin(h / 7));
    case 'cap.EE.import': return 700 + 200 * Math.cos(h / 7);
    default: return null;
  }
}

/** A made-up day-ahead price, €/MWh, per 15 minutes: higher by day, sometimes negative at night. */
function dayAhead(t: number): number {
  const q = t - (t % 900);
  const h = q / 3600;
  const hourOfDay = (((h + 2) % 24) + 24) % 24;
  const daily = Math.sin(((hourOfDay - 6) / 24) * 2 * Math.PI - Math.PI / 2);
  return Math.round((45 + 35 * daily + 15 * Math.sin(h / 9) + 8 * Math.sin(q / 2700)) * 100) / 100;
}

const FORWARD = new Set(['fc.solar', 'fc.consumption', 'fc.wind', 'price.dayAhead', 'cap.SE1.export', 'cap.SE1.import', 'cap.SE3.export', 'cap.SE3.import', 'cap.EE.export', 'cap.EE.import']);
const QUARTERLY = new Set([...FORWARD, 'sys.kineticEnergy', 'reg.upSA', 'reg.downSA', 'reg.upDA', 'reg.downDA', 'price.imbalance420', 'price.imbalance421']);

/** Any demo series at time t: flows, production types, totals, System and Market series. */
function value(key: string, t: number): number {
  const o = other(key, t);
  if (o != null) return o;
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
    timestamps: {
      gridState: iso(t), consumptionMw: iso(t), productionMw: iso(t), frequencyHz: iso(t),
      kineticEnergyGws: iso(cap(t)), regulationUpMw: iso(cap(t) - 900), regulationDownMw: iso(cap(t) - 900),
      co2Consumed: iso(t), co2Produced: iso(t), boilersMw: iso(t), batteryMw: iso(t), batteryDischargeMw: iso(t),
      temperatureOulu: iso(t), temperatureRovaniemi: iso(t),
    },
    frequencyHz: Math.round(value('sys.frequency', t) * 1000) / 1000,
    kineticEnergyGws: Math.round(value('sys.kineticEnergy', cap(t))),
    regulationUpMw: Math.round(value('reg.upSA', cap(t) - 900)),
    regulationDownMw: Math.round(-value('reg.downSA', cap(t) - 900)),
    co2Consumed: Math.round(value('sys.co2Consumed', t) * 10) / 10,
    co2Produced: Math.round(value('sys.co2Produced', t) * 10) / 10,
    boilersMw: Math.round(value('sys.boilers', t)),
    batteryMw: Math.round(value('sys.battery', t)),
    batteryDischargeMw: Math.round(value('sys.batteryDischarge', t)),
    batteryCapacityMw: 2330,
    temperatureOulu: Math.round(value('temp.oulu', t) * 10) / 10,
    temperatureRovaniemi: Math.round(value('temp.rovaniemi', t) * 10) / 10,
    prices: {
      dayAheadEurMwh: dayAhead(t),
      dayAheadT: iso(cap(t)),
      imbalance420: { eurMwh: Math.round(value('price.imbalance420', cap(t) - 900) * 100) / 100, t: iso(cap(t) - 900) },
      imbalance421: { eurMwh: Math.round(value('price.imbalance421', cap(t) - 900) * 100) / 100, t: iso(cap(t) - 900) },
    },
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
    nuclearUnits: {
      OL1: prod('OL1', 'nuclear.OL1'),
      OL2: prod('OL2', 'nuclear.OL2'),
      OL3: prod('OL3', 'nuclear.OL3'),
      LO1: prod('LO1', 'nuclear.LO1', t - (t % 3600) - 3600),
      LO2: prod('LO2', 'nuclear.LO2', t - (t % 3600) - 3600),
    },
    borders: {
      SE1: border('SE1', 'AC', [1500, 2000]),
      SE3: border('SE3', 'DC', [1200, 1200]),
      EE: border('EE', 'DC', [1016, 1016]),
      NO: border('NO', 'AC'),
      AX_SE: border('AX_SE', 'AC'),
    },
    outages: demoOutageSummary(now),
    source: 'Fingrid (CC BY 4.0)',
    serverStatus: { status: 'ok', fingrid: { state: 'ok', staleDatasets: 0 }, entsoe: { state: 'not_configured' } },
  };
}

export function demoHistory(keys: string[], range: HistoryRange, now: Date, full = false): History {
  const end = latestPeriod(now);
  const start = end - HOURS[range] * 3600;
  const step = range === '7d' && !full ? 900 : 180;
  const series: History['series'] = {};
  for (const key of keys) {
    const t: number[] = [];
    const v: number[] = [];
    // Forecasts, capacities and prices reach into the future, as on the server.
    const forecast = FORWARD.has(key);
    const st = QUARTERLY.has(key) ? Math.max(step, 900) : step;
    // Day-ahead prices run to the end of today, or of tomorrow once published at about 14:00.
    const midnight = helsinkiMidnight(now);
    const published = (now.getTime() / 1000 - midnight) / 3600 >= 14;
    const priceEnd = midnight + (published ? 48 : 24) * 3600 - 900;
    const last = forecast ? (key === 'price.dayAhead' ? priceEnd : end + 48 * 3600) : end;
    for (let s = start - (start % st); s <= last; s += st) {
      t.push(s);
      v.push(Math.round(value(key, s) * 1000) / 1000);
    }
    series[key] = { key, unit: 'MW', kind: forecast ? 'forecast' : 'measured', t, v };
  }
  return { from: iso(start), to: iso(end), resolution: range === '7d' && !full ? '15m' : 'full', series };
}

/** Made-up outages: two unplanned now (one wind), one planned now, two coming. */
function demoOutageList(now: Date): Outage[] {
  const h = 3600_000;
  const at = (hours: number) => new Date(Math.floor(now.getTime() / h) * h + hours * h).toISOString();
  return [
    { id: 'demo-1', unit: 'Demo CHP 2', plant: 'Demo Power Plant', fuel: 'biomass', installedMw: 340, unavailableMw: 340, maxUnavailableMw: 340, planned: false, active: true, start: at(-3), end: at(20), reason: 'Boiler tube leak (demo)' },
    { id: 'demo-5', unit: 'Demo Wind Farm', plant: null, fuel: 'wind', installedMw: 430, unavailableMw: 380, maxUnavailableMw: 390, planned: false, active: true, start: at(-20), end: at(10), reason: 'Icing (demo)' },
    { id: 'demo-2', unit: 'Loviisa 2', plant: 'Loviisa', fuel: 'nuclear', installedMw: 507, unavailableMw: 250, maxUnavailableMw: 250, planned: true, active: true, start: at(-30), end: at(40), reason: 'Reduced output for maintenance (demo)' },
    { id: 'demo-3', unit: 'Demo Hydro 1', plant: 'Demo River', fuel: 'hydro', installedMw: 120, unavailableMw: null, maxUnavailableMw: 120, planned: true, active: false, start: at(26), end: at(60), reason: null },
    { id: 'demo-4', unit: 'Olkiluoto 1', plant: 'Olkiluoto', fuel: 'nuclear', installedMw: 890, unavailableMw: null, maxUnavailableMw: 890, planned: true, active: false, start: at(5 * 24), end: at(20 * 24), reason: 'Annual outage (demo)' },
  ];
}

/** Made-up border outages: one SE1 line now (both directions), one EstLink upcoming. */
function demoTransmission(now: Date): TransmissionOutage[] {
  const h = 3600_000;
  const at = (hours: number) => new Date(Math.floor(now.getTime() / h) * h + hours * h).toISOString();
  return [
    { id: 'demo-t1', border: 'SE1', direction: 'export', assets: ['Demo 400 kV line'], assetType: 'ac', availableMw: 1100, minAvailableMw: 1100, planned: true, active: true, start: at(-6), end: at(18), reason: 'Maintenance (demo)' },
    { id: 'demo-t1/2', border: 'SE1', direction: 'import', assets: ['Demo 400 kV line'], assetType: 'ac', availableMw: 1500, minAvailableMw: 1500, planned: true, active: true, start: at(-6), end: at(18), reason: 'Maintenance (demo)' },
    { id: 'demo-t2', border: 'EE', direction: 'export', assets: ['Demo DC cable 2'], assetType: 'dc', availableMw: null, minAvailableMw: 358, planned: true, active: false, start: at(48), end: at(96), reason: null },
  ];
}

function demoOutageSummary(now: Date): Snapshot['outages'] {
  const active = demoOutageList(now).filter((o) => o.active);
  return {
    unavailableMw: active.reduce((s, o) => s + (o.unavailableMw ?? 0), 0),
    unplannedMw: active.filter((o) => !o.planned).reduce((s, o) => s + (o.unavailableMw ?? 0), 0),
    count: active.length,
    updated: now.toISOString(),
    active,
    transmission: demoTransmission(now).filter((o) => o.active),
  };
}

export function demoOutages(now: Date): OutageList {
  return { generatedAt: now.toISOString(), updated: now.toISOString(), days: 7, alertMw: 300, outages: demoOutageList(now).filter((o) => Date.parse(o.start ?? '') < now.getTime() + 7 * 86400_000), transmission: demoTransmission(now) };
}

/** Made-up frequency events: one from elsewhere at a market change, one caused in Finland, one jump inside the band. */
export function demoEvents(now: Date): EventList {
  const h = 3600_000;
  const at = (hours: number, minutes = 0) => new Date(Math.floor(now.getTime() / h) * h + hours * h + minutes * 60_000 - 9_000).toISOString();
  return {
    generatedAt: now.toISOString(),
    days: 7,
    events: [
      {
        start: at(-5), end: at(-5, 24), settled: true, readingsOutside: 11, direction: 'over', extremeHz: 50.147, sudden: true, marketBoundary: 'hour',
        cause: 'elsewhere', finlandMw: 51, neededMw: 732,
        changes: [{ key: 'flow.SE3', beforeMw: -330, afterMw: -201 }, { key: 'flow.SE1', beforeMw: -1853, afterMw: -1934 }, { key: 'flow.EE', beforeMw: 987, afterMw: 946 }],
        nordic: { checkedAt: at(-4), queries: 24, failed: 0, outages: [] },
        schedule: { checkedAt: at(-4), netChangeMw: -1240, rank: 2, of: 95, links: [{ name: 'NO2–DE', beforeMw: 1400, afterMw: 600 }, { name: 'SE4–LT', beforeMw: 700, afterMw: 260 }], missing: ['NO2–GB'] },
      },
      {
        start: at(-30, 17), end: at(-30, 22), settled: true, readingsOutside: 5, direction: 'under', extremeHz: 49.842, sudden: true, marketBoundary: null,
        cause: 'finland', finlandMw: 905, neededMw: 850,
        changes: [{ key: 'prod.nuclear', beforeMw: 4238, afterMw: 3348 }, { key: 'flow.SE1', beforeMw: -900, afterMw: -1790 }],
        nordic: { checkedAt: at(-29), queries: 35, failed: 0, outages: [{ place: 'FI', name: 'Demo reactor 1', mw: 890, link: false, start: at(-30, 17), reason: 'Demo' }] },
      },
      {
        start: at(-50, 30), end: at(-50, 30), settled: true, readingsOutside: 0, direction: 'under', extremeHz: 49.92, sudden: true, marketBoundary: 'quarter',
        cause: 'partly', finlandMw: 160, neededMw: 510, changes: [{ key: 'sys.consumption', beforeMw: 10100, afterMw: 10250 }],
        nordic: { checkedAt: at(-49), queries: 35, failed: 2, outages: [] },
      },
    ],
  };
}
