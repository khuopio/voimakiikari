import { describe, expect, it } from 'vitest';
import { borderStates, capacityUse, direction, isStale, netPosition, quietBorders } from './transfers';
import { parseMap, MAP_W, MAP_H, px, py } from './map';
import type { Snapshot } from './model';

const now = new Date('2026-12-12T10:30:00Z');

const snapshot: Snapshot = {
  time: '2026-12-12T10:24:00Z',
  consumptionMw: 10000,
  borders: {
    SE1: { link: 'AC', mw: -800, t: '2026-12-12T10:24:00Z', exportCapMw: 1500, importCapMw: 2000, capT: '2026-12-12T10:15:00Z' },
    SE3: { link: 'DC', mw: 400, t: '2026-12-12T10:24:00Z' },
    EE: { link: 'DC', mw: 300, t: '2026-12-12T09:00:00Z' },
    AX_SE: { link: 'AC', mw: -50, t: '2026-12-12T10:24:00Z' },
  },
};

describe('transfers', () => {
  it('reads direction with a small dead band', () => {
    expect(direction(10)).toBe('export');
    expect(direction(-10)).toBe('import');
    expect(direction(0.2)).toBe('none');
    expect(direction(null)).toBe('none');
  });

  it('calls a flow stale after three polling intervals past its period', () => {
    const start = new Date('2026-12-12T10:15:00Z');
    expect(isStale(start, 3, 3, new Date('2026-12-12T10:27:00Z'))).toBe(false);
    expect(isStale(start, 3, 3, new Date('2026-12-12T10:27:01Z'))).toBe(true);
    expect(isStale(null, 3, 3, now)).toBe(false);
  });

  it('builds one state per registry border', () => {
    const states = borderStates(snapshot, now);
    expect(states.map((s) => s.border.code)).toEqual(['SE1', 'SE3', 'EE', 'NO', 'AX_SE']);
    const ee = states.find((s) => s.border.code === 'EE')!;
    expect(ee.stale).toBe(true);
    const no = states.find((s) => s.border.code === 'NO')!;
    expect(no.mw).toBeNull();
  });

  it('leaves Åland out of the net position', () => {
    const net = netPosition(borderStates(snapshot, now), 10000)!;
    expect(net.mw).toBe(-100);
    expect(net.shareOfConsumption).toBeCloseTo(1);
    expect(net.stale).toBe(true);
  });

  it('measures capacity use against the link size, not the intraday capacity', () => {
    const se1 = borderStates(snapshot, now)[0];
    // 800 MW import on the 2,000 MW link; the 2,000 MW intraday import figure plays no part.
    expect(capacityUse(se1)).toBeCloseTo(0.4);
    const se3 = borderStates({ borders: { SE3: { mw: 1194, exportCapMw: 309, importCapMw: 1200 } } }, now)[1];
    expect(capacityUse(se3)).toBeCloseTo(1194 / 1200);
    const no = borderStates(snapshot, now)[3];
    expect(capacityUse(no)).toBeNull();
  });

  it('finds borders that were quiet all day', () => {
    const states = borderStates({ borders: { ...snapshot.borders, NO: { link: 'AC', mw: 0, t: '2026-12-12T10:24:00Z' } } }, now);
    const quiet = quietBorders(states, {
      series: {
        'flow.NO': { t: [1, 2, 3], v: [0, 0, null] },
        'flow.SE3': { t: [1, 2], v: [0, 400] },
      },
    });
    expect([...quiet]).toEqual(['NO']);
    expect(quietBorders(states, null).size).toBe(0);
  });
});

describe('map', () => {
  it('parses shapes in hundredths of a degree', () => {
    const shapes = parseMap('FI 2500,6000 2600,6100 2700,6000\nbad\n');
    expect(shapes).toHaveLength(1);
    expect(shapes[0].points[1]).toEqual([26, 61]);
  });

  it('projects the corners of the map onto the viewBox', () => {
    expect(px(15.5)).toBeCloseTo(0);
    expect(px(32.5)).toBeCloseTo(MAP_W);
    expect(py(70.3)).toBeCloseTo(0);
    expect(py(58.5)).toBeCloseTo(MAP_H);
  });
});
