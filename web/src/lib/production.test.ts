import { describe, expect, it } from 'vitest';
import { consumptionVsForecast, forecastRange, helsinkiMidnight, productionSummary, reactorRows, stack, windVsForecast } from './production';
import { netImportSeries, statusSummary } from './status';
import type { History, Snapshot } from './model';

const now = new Date('2026-12-16T10:30:00Z'); // 12:30 in Helsinki
const t0 = Date.parse('2026-12-16T10:21:00Z') / 1000;

const snapshot: Snapshot = {
  gridState: 'normal',
  consumptionMw: 11000,
  productionMw: 10000,
  windCapacityMw: 10000,
  timestamps: { gridState: '2026-12-16T10:24:00Z', consumptionMw: '2026-12-16T10:24:00Z', productionMw: '2026-12-16T09:00:00Z' },
  production: {
    nuclear: { mw: 4000, t: '2026-12-16T10:24:00Z' },
    wind: { mw: 3000, t: '2026-12-16T10:24:00Z' },
    districtHeating: { mw: 1000, t: '2026-12-16T10:24:00Z' },
    solar: { mw: 0, t: '2026-12-16T10:15:00Z', estimate: true },
  },
  borders: {
    SE1: { mw: -800, t: '2026-12-16T10:24:00Z' },
    EE: { mw: 300, t: '2026-12-16T10:24:00Z' },
    AX_SE: { mw: -50, t: '2026-12-16T10:24:00Z' },
  },
};

const history: History = {
  series: {
    'prod.wind': { t: [t0 - 86400, t0, t0 + 180], v: [9999, 2900, 3000] },
    'fc.solar': { t: [t0, t0 + 3600], v: [10, 500] },
    'sys.consumption': { t: [t0, t0 + 180], v: [10950, 11000] },
    'flow.SE1': { t: [t0, t0 + 180], v: [-700, -800] },
    'flow.EE': { t: [t0, t0 + 180], v: [300, 300] },
    'flow.AX_SE': { t: [t0, t0 + 180], v: [-50, -50] },
  },
};

describe('production', () => {
  it('finds midnight in Finnish time', () => {
    expect(helsinkiMidnight(now)).toBe(Date.parse('2026-12-15T22:00:00Z') / 1000);
  });

  it('sorts rows, shares and fossil-free share', () => {
    const s = productionSummary(snapshot, history, now);
    expect(s.rows[0].type.key).toBe('nuclear');
    expect(s.totalMw).toBe(8000);
    expect(s.fossilFreePct).toBeCloseTo(87.5);
    expect(s.windOfCapacityPct).toBeCloseTo(30);
    const wind = s.rows.find((r) => r.type.key === 'wind')!;
    expect(wind.sharePct).toBeCloseTo(37.5);
    expect(wind.changeMw).toBe(100);
    // Yesterday's 9999 is not today's.
    expect(wind.dayMaxMw).toBe(3000);
  });

  it('leaves out forecasts after now and has no change for them', () => {
    const solar = productionSummary(snapshot, history, now).rows.find((r) => r.type.key === 'solar')!;
    expect(solar.changeMw).toBeNull();
    expect(solar.dayMaxMw).toBe(10);
  });

  it('stacks layers bottom first and holds a 15-minute value', () => {
    const s = stack(history, t0 - 600, t0 + 180);
    expect(s.t).toEqual([t0, t0 + 180]);
    const wind = s.tops[1];
    const solar = s.tops[7];
    expect(wind).toEqual([2900, 3000]);
    expect(solar).toEqual([2910, 3010]);
    expect(s.own[7]).toEqual([10, 10]);
  });
});

describe('status', () => {
  it('builds net import from the mainland flows only', () => {
    const net = netImportSeries(history);
    expect(net.v).toEqual([400, 500]);
  });

  it('summarises the headline numbers', () => {
    const s = statusSummary(snapshot, history, now);
    expect(s.gridState).toBe('normal');
    expect(s.gridStateStale).toBe(false);
    expect(s.consumption.changeMw).toBe(50);
    expect(s.production.stale).toBe(true);
    expect(s.netImport.mw).toBe(500);
    expect(s.netImport.changeMw).toBe(100);
  });
});

describe('reactorRows', () => {
  it('lists reactors in plant order and marks old values stale by each source', () => {
    const snap: Snapshot = {
      nuclearUnits: {
        OL1: { mw: 893.8, t: '2026-12-16T10:25:00Z' },
        OL2: { mw: 742.9, t: '2026-12-16T09:00:00Z' },
        OL3: { mw: 1565.7, t: '2026-12-16T10:25:00Z' },
        LO1: { mw: 507, t: '2026-12-16T08:00:00Z' },
        LO2: { mw: null, t: null },
      },
    };
    const h: History = { series: { 'nuclear.OL3': { t: [t0 - 600, t0], v: [1560, 1565.7] } } };
    const rows = reactorRows(snap, h, now);
    // LO2 has never had a value, so it is left out.
    expect(rows.map((r) => r.reactor.code)).toEqual(['OL1', 'OL2', 'OL3', 'LO1']);
    expect(rows[0].stale).toBe(false);
    expect(rows[1].stale).toBe(true); // 90 min old, TVO updates every 5 min
    expect(rows[3].stale).toBe(false); // Loviisa: hourly and an hour late is normal
    expect(rows[2].sparkline.v).toEqual([1560, 1565.7]);
  });

  it('is empty when the server sends no reactor data', () => {
    expect(reactorRows(snapshot, null, now)).toEqual([]);
  });
});

describe('forecastRange', () => {
  it('covers only the coming hours', () => {
    const now = 1_000_000;
    const h = { series: { 'fc.wind': { t: [now - 3600, now, now + 3600, now + 30 * 3600], v: [9000, 1000, 3000, 9999] } } } as History;
    expect(forecastRange(h, 'fc.wind', now, 24)).toEqual({ min: 1000, max: 3000 });
    expect(forecastRange(h, 'fc.wind', now + 31 * 3600, 24)).toBeNull();
  });
});

describe('windVsForecast', () => {
  // The snapshot's wind value: 3000 MW.
  const windT = Date.parse(snapshot.production!.wind!.t!) / 1000;
  const period = windT - (windT % 900);
  const fc = (t: number[], v: number[]) => ({ series: { 'fc.wind': { t, v } } }) as History;

  it('compares with the forecast for the period of the measurement', () => {
    const h = fc([period - 900, period, period + 900], [1000, 3400, 5000]);
    expect(windVsForecast(snapshot, h, now)).toBe(-400);
    expect(windVsForecast(snapshot, fc([period], [2900]), now)).toBe(100);
  });

  it('is null without a forecast for that period or with stale wind data', () => {
    expect(windVsForecast(snapshot, null, now)).toBeNull();
    expect(windVsForecast(snapshot, fc([period - 3600, period + 900], [1000, 5000]), now)).toBeNull();
    const later = new Date(now.getTime() + 6 * 3600_000);
    expect(windVsForecast(snapshot, fc([period], [2900]), later)).toBeNull();
  });
});

describe('consumptionVsForecast', () => {
  // The snapshot's consumption: 11000 MW at 10:24, in the 10:15 period.
  const period = Date.parse('2026-12-16T10:15:00Z') / 1000;
  const fc = (t: number[], v: number[]) => ({ series: { 'fc.consumption': { t, v } } }) as History;

  it('compares with the forecast for the period of the measurement', () => {
    expect(consumptionVsForecast(snapshot, fc([period - 900, period, period + 900], [9000, 10800, 12000]), now)).toBe(200);
  });

  it('is null without a forecast for that period or with stale consumption', () => {
    expect(consumptionVsForecast(snapshot, null, now)).toBeNull();
    expect(consumptionVsForecast(snapshot, fc([period - 3600, period + 900], [9000, 12000]), now)).toBeNull();
    expect(consumptionVsForecast(snapshot, fc([period], [10800]), new Date(now.getTime() + 6 * 3600_000))).toBeNull();
  });
});
