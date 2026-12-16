import type { History } from './model';

/** One series' points, oldest first, missing values dropped (as the app's Points). */
export interface Points {
  t: number[];
  v: number[];
}

export const EMPTY: Points = { t: [], v: [] };

export function points(history: History | null | undefined, key: string): Points {
  const s = history?.series[key];
  if (!s) return EMPTY;
  const t: number[] = [];
  const v: number[] = [];
  const n = Math.min(s.t.length, s.v.length);
  for (let i = 0; i < n; i++) {
    const x = s.v[i];
    if (x == null) continue;
    t.push(s.t[i]);
    v.push(x);
  }
  return { t, v };
}

/** Points at or after [from] and, if given, at or before [to] (epoch seconds). */
export function between(p: Points, from: number, to = Infinity): Points {
  const t: number[] = [];
  const v: number[] = [];
  p.t.forEach((x, i) => {
    if (x >= from && x <= to) {
      t.push(x);
      v.push(p.v[i]);
    }
  });
  return { t, v };
}

/** Latest value minus the one before it: the change over one period. */
export function lastChange(p: Points): number | null {
  const n = p.t.length;
  return n >= 2 ? p.v[n - 1] - p.v[n - 2] : null;
}

/** Value in force at [at]: the latest point at or before it, if not older than [maxAge] seconds. */
export function valueAt(p: Points, at: number, maxAge: number): number | null {
  let lo = 0;
  let hi = p.t.length - 1;
  let found = -1;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    if (p.t[mid] <= at) {
      found = mid;
      lo = mid + 1;
    } else hi = mid - 1;
  }
  if (found < 0 || at - p.t[found] > maxAge) return null;
  return p.v[found];
}
