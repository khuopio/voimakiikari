import { describe, expect, it } from 'vitest';
import type { Outage, Snapshot } from './model';
import { alertLevel, borderOutages, groupTransmission, groupOutages, outageAlerts, outageLevel, outageName, reactorOf, reactorOutages, typeOutages } from './outages';

const o = (p: Partial<Outage>): Outage => ({ id: p.id ?? Math.random().toString(), ...p });

describe('outages', () => {
  it('matches reactors by unit name', () => {
    expect(reactorOf(o({ unit: 'Olkiluoto 3' }))?.code).toBe('OL3');
    expect(reactorOf(o({ unit: 'LOVIISA_2' }))?.code).toBe('LO2');
    expect(reactorOf(o({ unit: 'OL1' }))?.code).toBe('OL1');
    expect(reactorOf(o({ unit: 'Olkiluoto 2 B2' }))?.code).toBe('OL2');
    expect(reactorOf(o({ unit: 'Loviisa 12' }))).toBeNull();
    expect(reactorOf(o({ unit: 'Olkiluoto' }))).toBeNull();
  });

  it('alerts on big unplanned outages, wind in yellow', () => {
    const snap: Snapshot = {
      outages: {
        active: [
          o({ id: 'a', unit: 'A', planned: false, unavailableMw: 300 }),
          o({ id: 'b', unit: 'B', planned: false, unavailableMw: 299 }),
          o({ id: 'c', unit: 'C', planned: true, unavailableMw: 1600 }),
          o({ id: 'd', unit: 'Kosolankankaan tuulivoimapuisto', fuel: 'wind', planned: false, unavailableMw: 390 }),
        ],
      },
    };
    expect(outageAlerts(snap).map((x) => x.id)).toEqual(['a', 'd']);
    expect(alertLevel(outageAlerts(snap))).toBe('red');
    expect(alertLevel(outageAlerts(snap).filter((x) => x.id === 'd'))).toBe('yellow');
    expect(outageLevel(o({ planned: true }))).toBeNull();
    expect(outageAlerts({})).toEqual([]);
  });

  it('keeps the biggest outage per reactor', () => {
    const snap: Snapshot = { outages: { active: [o({ id: 'x', unit: 'OL2', unavailableMw: 100 }), o({ id: 'y', unit: 'Olkiluoto 2', unavailableMw: 890 })] } };
    expect(reactorOutages(snap).get('OL2')?.id).toBe('y');
  });

  it('finds outages for production type rows', () => {
    const snap: Snapshot = { outages: { active: [o({ fuel: 'wind', planned: false }), o({ fuel: 'peat', planned: false }), o({ fuel: 'storage' })] } };
    expect(typeOutages(snap, 'wind')).toEqual({ count: 1, red: false });
    expect(typeOutages(snap, 'hydro')).toEqual({ count: 0, red: false });
    expect(typeOutages(snap, 'districtHeating')).toEqual({ count: 1, red: true });
    expect(typeOutages(snap, 'industrial')).toEqual({ count: 1, red: true });
    expect(typeOutages(null, 'wind').count).toBe(0);
  });

  it('groups active and upcoming', () => {
    const now = new Date('2026-12-19T12:00:00Z');
    const g = groupOutages(
      [
        o({ id: 'up', start: '2026-12-20T00:00:00Z', end: '2026-12-21T00:00:00Z' }),
        o({ id: 'small', start: '2026-12-19T00:00:00Z', end: '2026-12-20T00:00:00Z', unavailableMw: 50 }),
        o({ id: 'big', start: '2026-12-19T00:00:00Z', end: '2026-12-20T00:00:00Z', unavailableMw: 500 }),
        o({ id: 'over', start: '2026-12-18T00:00:00Z', end: '2026-12-19T11:00:00Z' }),
      ],
      now,
    );
    expect(g.active.map((x) => x.id)).toEqual(['big', 'small']);
    expect(g.upcoming.map((x) => x.id)).toEqual(['up']);
  });

  it('names unit with plant when it adds something', () => {
    expect(outageName(o({ unit: 'G1', plant: 'Imatra' }))).toBe('G1 (Imatra)');
    expect(outageName(o({ unit: 'Olkiluoto 3', plant: 'Olkiluoto' }))).toBe('Olkiluoto 3');
  });

  it('groups border outages', () => {
    const now = new Date('2026-12-19T12:00:00Z');
    const g = groupTransmission(
      [
        { id: 'later', border: 'EE', start: '2026-12-21T00:00:00Z', end: '2026-12-22T00:00:00Z' },
        { id: 'now', border: 'SE1', start: '2026-12-19T00:00:00Z', end: '2026-12-20T00:00:00Z' },
        { id: 'over', border: 'SE3', start: '2026-12-18T00:00:00Z', end: '2026-12-19T00:00:00Z' },
      ],
      now,
    );
    expect(g.active.map((x) => x.id)).toEqual(['now']);
    expect(g.upcoming.map((x) => x.id)).toEqual(['later']);
    const by = borderOutages({ outages: { transmission: [{ id: 'a', border: 'SE1' }, { id: 'b', border: 'SE1' }, { id: 'c', border: null }] } });
    expect(by.get('SE1')?.map((x) => x.id)).toEqual(['a', 'b']);
    expect(by.size).toBe(1);
  });
});
