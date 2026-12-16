import { describe, expect, it } from 'vitest';
import { convertPrice, currentPeriod, priceDays } from './market';
import { regulationSeries } from './system';
import { borderStates } from './transfers';

describe('market', () => {
  it('converts €/MWh to c/kWh and adds VAT', () => {
    expect(convertPrice(100, 'eurMwh', false)).toBe(100);
    expect(convertPrice(100, 'cKwh', false)).toBe(10);
    expect(convertPrice(100, 'cKwh', true)).toBeCloseTo(12.55);
  });

  it('splits prices into Finnish days with low, high and a time-weighted average', () => {
    const now = new Date('2026-12-16T10:05:00Z'); // 12:05 in Helsinki
    const midnight = Date.parse('2026-12-15T22:00:00Z') / 1000;
    const t = [midnight - 900, midnight, midnight + 900, midnight + 1800, midnight + 86400];
    const v = [999, 10, 20, 30, 50];
    const { today, tomorrow } = priceDays({ t, v }, now);
    expect(today.periods.map((p) => p.eurMwh)).toEqual([10, 20, 30]);
    expect(today.low).toBe(10);
    expect(today.high).toBe(30);
    expect(today.average).toBeCloseTo(20);
    expect(tomorrow.periods.map((p) => p.eurMwh)).toEqual([50]);
    expect(currentPeriod(today, new Date((midnight + 1000) * 1000))?.eurMwh).toBe(20);
    expect(currentPeriod(today, now)).toBeNull();
  });
});

describe('system', () => {
  it('adds scheduled and direct regulation as positive MW', () => {
    const r = regulationSeries({ t: [0, 900], v: [-50, -20] }, { t: [900, 1800], v: [-5, -7] });
    expect(r).toEqual({ t: [0, 900, 1800], v: [50, 25, 7] });
  });

  it('shows capacities as magnitudes', () => {
    const states = borderStates({ borders: { EE: { mw: 600, exportCapMw: -1016, importCapMw: 1016 } } }, new Date());
    const ee = states.find((s) => s.border.code === 'EE')!;
    expect(ee.exportCapMw).toBe(1016);
  });
});
