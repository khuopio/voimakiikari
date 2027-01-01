import { describe, expect, it } from 'vitest';
import { demoHistory } from '../mock/demo';
import { HISTORY_RANGES } from './model';
import { productionTypes } from './registry';
import { chartSpan, productionChart, RANGE_HOURS, wallCharts, type WallChartId } from './wallCharts';

const now = new Date('2026-12-31T10:00:00Z');
const nowS = now.getTime() / 1000;
const charts = wallCharts({ convert: (v) => v / 10, unit: 'c/kWh', decimals: 2, axisDecimals: 1 });

describe('control room charts', () => {
  it('loads every series its lines need, in every range', () => {
    for (const id of Object.keys(charts) as WallChartId[]) {
      for (const range of HISTORY_RANGES) {
        const h = demoHistory(charts[id].keys, range, now);
        const s = chartSpan(charts[id], range, nowS, h);
        const lines = charts[id].lines(h, s);
        expect(lines.length, id).toBeGreaterThan(0);
        for (const l of lines) {
          expect(l.t.length, `${id} ${l.key} ${range}`).toBeGreaterThan(0);
          expect(l.t[0]).toBeGreaterThanOrEqual(nowS - RANGE_HOURS[range] * 3600);
          expect(l.t.at(-1)).toBeLessThanOrEqual(s.to);
        }
      }
    }
  });

  it('has a chart for every production type', () => {
    for (const type of productionTypes) {
      const chart = productionChart(type);
      const h = demoHistory(chart.keys, '24h', now);
      for (const l of chart.lines(h, chartSpan(chart, '24h', nowS, h))) expect(l.t.length, type.key).toBeGreaterThan(0);
    }
  });

  it('reaches past now only for forecasts and prices', () => {
    expect(chartSpan(charts.frequency, '24h', nowS, null).to).toBe(nowS);
    expect(chartSpan(charts.wind, '24h', nowS, null).to).toBe(nowS + 8 * 3600);
    expect(chartSpan(charts.dayAhead, '24h', nowS, null).to).toBe(nowS);
    const h = demoHistory(charts.dayAhead.keys, '24h', now);
    // Noon in Helsinki: today's prices end at midnight, 12 h ahead.
    expect(chartSpan(charts.dayAhead, '24h', nowS, h).to).toBe(nowS + 12 * 3600);
    expect(chartSpan(charts.dayAhead, '6h', nowS, h).to).toBe(nowS + 3 * 3600);
  });
});
