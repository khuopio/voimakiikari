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

/** The usual step between times: the median. */
export function usualStep(t: number[]): number {
  const steps = t.slice(1).map((x, i) => x - t[i]).sort((a, b) => a - b);
  return steps.length ? steps[Math.floor(steps.length / 2)] : 0;
}

/** True when [t] starts with 15-minute averages and goes on with closer readings (see the server's resolution=full). */
export function startsCoarse(t: number[]): boolean {
  return t.length > 2 && t[1] - t[0] >= 900 && usualStep(t.slice(-20)) < 900;
}

/**
 * Whether values are missing between t[i - 1] and t[i]: more than four usual steps, and longer than the
 * steps on both sides. The second rule keeps older 15-minute averages joined up when newer readings
 * in the same series are a minute apart.
 */
export function isGap(t: number[], i: number, step: number): boolean {
  const d = t[i] - t[i - 1];
  if (step <= 0 || d <= 4 * step) return false;
  const beside = Math.max(i >= 2 ? t[i - 1] - t[i - 2] : 0, i + 1 < t.length ? t[i + 1] - t[i] : 0);
  return d >= 1800 || d > 2 * beside;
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
