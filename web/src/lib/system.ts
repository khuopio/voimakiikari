import type { History, Snapshot } from './model';
import { REGULATION_KEYS } from './registry';
import { points, type Points } from './series';
import { isStale, parseTime } from './transfers';

/** A latest value with its time and whether it is out of date. */
export interface Reading {
  value: number | null;
  time: Date | null;
  stale: boolean;
}

/** Reads a top-level snapshot number and its timestamp. */
export function reading(
  snapshot: Snapshot | null,
  spec: { field: string; periodMin: number; pollMin: number },
  now: Date,
): Reading {
  const raw = (snapshot as Record<string, unknown> | null)?.[spec.field];
  const time = parseTime(snapshot?.timestamps?.[spec.field]);
  return {
    value: typeof raw === 'number' ? raw : null,
    time,
    stale: isStale(time, spec.periodMin, spec.pollMin, now),
  };
}

/**
 * Nordic inertia levels for kinetic energy (dataset 260), as in the app's domain/Alerts.kt:
 * yellow below 150 GWs and red below 120 GWs, the FCR-D design levels in the Nordic TSOs'
 * 2025 minimum inertia report. Not official alarm limits.
 */
export const INERTIA_LOW_GWS = 150;
export const INERTIA_VERY_LOW_GWS = 120;

export type InertiaLevel = 'normal' | 'low' | 'veryLow';

export function inertiaLevel(gws: number | null): InertiaLevel | null {
  if (gws == null) return null;
  if (gws < INERTIA_VERY_LOW_GWS) return 'veryLow';
  if (gws < INERTIA_LOW_GWS) return 'low';
  return 'normal';
}

/** The normal Nordic frequency band. */
export const NORMAL_FREQUENCY: [number, number] = [49.9, 50.1];

/** Which side of the normal band a frequency is on; the band's edges are normal. */
export function frequencyLevel(hz: number | null): 'low' | 'normal' | 'high' | null {
  if (hz == null) return null;
  if (hz < NORMAL_FREQUENCY[0]) return 'low';
  if (hz > NORMAL_FREQUENCY[1]) return 'high';
  return 'normal';
}

/**
 * Activated regulation per quarter hour as positive MW: scheduled plus direct activation in
 * the same quarter hour, as in the app's domain/Regulation.kt.
 */
export function regulationSeries(scheduled: Points, direct: Points): Points {
  const times = [...new Set([...scheduled.t, ...direct.t])].sort((a, b) => a - b);
  const at = (p: Points, x: number) => {
    const i = p.t.indexOf(x);
    return i < 0 ? 0 : Math.abs(p.v[i]);
  };
  return { t: times, v: times.map((x) => at(scheduled, x) + at(direct, x)) };
}

export function regulation(history: History | null) {
  return {
    up: regulationSeries(points(history, REGULATION_KEYS.upSA), points(history, REGULATION_KEYS.upDA)),
    down: regulationSeries(points(history, REGULATION_KEYS.downSA), points(history, REGULATION_KEYS.downDA)),
  };
}
