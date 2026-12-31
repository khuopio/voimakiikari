import { describe, expect, it } from 'vitest';
import { isGap, startsCoarse, usualStep } from './series';

const run = (from: number, step: number, n: number) => Array.from({ length: n }, (_, i) => from + i * step);
const gaps = (t: number[]) => t.map((_, i) => i).filter((i) => i > 0 && isGap(t, i, usualStep(t)));

describe('gaps', () => {
  it('joins 15-minute averages followed by one-minute readings', () => {
    const t = [...run(0, 900, 20), ...run(20 * 900 + 420, 60, 100)];
    expect(gaps(t)).toEqual([]);
    expect(startsCoarse(t)).toBe(true);
  });

  it('still shows an outage in either part', () => {
    const t = [...run(0, 900, 10), ...run(20 * 900, 900, 10), ...run(30 * 900, 60, 100), ...run(30 * 900 + 100 * 60 + 600, 60, 100)];
    expect(gaps(t)).toEqual([10, 120]);
  });

  it('does not call a series coarse when all of it is quarter-hourly or all fine', () => {
    expect(startsCoarse(run(0, 900, 50))).toBe(false);
    expect(startsCoarse(run(0, 60, 50))).toBe(false);
  });
});
