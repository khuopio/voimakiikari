import { describe, expect, it } from 'vitest';
import { recentEvents, roundTens, topChanges } from './events';
import type { FrequencyEvent } from './model';

const event = (p: Partial<FrequencyEvent>): FrequencyEvent => ({ start: '2026-12-30T22:59:51Z', end: '2026-12-30T23:23:51Z', direction: 'over', extremeHz: 50.147, ...p });

describe('frequency events', () => {
  it('names the biggest changes, without totals and small ones', () => {
    const changes = [
      { key: 'sys.production', beforeMw: 9169, afterMw: 9304 },
      { key: 'flow.EE', beforeMw: 987, afterMw: 946 },
      { key: 'flow.SE3', beforeMw: -330, afterMw: -201 },
      { key: 'prod.wind', beforeMw: 909, afterMw: 921 },
      { key: 'flow.SE1', beforeMw: -1853, afterMw: -1934 },
      { key: 'sys.boilers', beforeMw: 0, afterMw: 500 },
    ];
    expect(topChanges(event({ changes })).map((c) => c.key)).toEqual(['flow.SE3', 'flow.SE1', 'flow.EE']);
    expect(topChanges(event({}))).toEqual([]);
  });

  it('counts events of the last 24 hours by their end', () => {
    expect(recentEvents([event({})], new Date('2026-12-31T23:20:00Z'))).toHaveLength(1);
    expect(recentEvents([event({})], new Date('2026-12-31T23:30:00Z'))).toHaveLength(0);
  });

  it('rounds the estimate', () => expect(roundTens(732)).toBe(730));
});
