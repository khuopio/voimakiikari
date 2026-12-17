import { borders, CAP_PERIOD_MIN, CAP_POLL_MIN, FLOW_PERIOD_MIN, FLOW_POLL_MIN, flowKey, type Border } from './registry';
import type { History, Snapshot } from './model';

/** Same rules as the Android app (android/.../domain/Transfers.kt). */
export const STALE_INTERVALS = 3;
export const ZERO_FLOW_MW = 0.5;

export type Direction = 'export' | 'import' | 'none';

export interface BorderState {
  border: Border;
  /** Positive = export from Finland (for Åland: from Åland to Sweden). */
  mw: number | null;
  time: Date | null;
  stale: boolean;
  exportCapMw: number | null;
  importCapMw: number | null;
  capStale: boolean;
  direction: Direction;
}

export function parseTime(s: string | null | undefined): Date | null {
  if (!s) return null;
  const d = new Date(s);
  return Number.isNaN(d.getTime()) ? null : d;
}

/** A value is stale once three polling intervals have passed since its period ended. */
export function isStale(start: Date | null, periodMin: number, pollMin: number, now: Date): boolean {
  if (!start) return false;
  const periodEnd = start.getTime() + periodMin * 60_000;
  return now.getTime() - periodEnd > pollMin * STALE_INTERVALS * 60_000;
}

export function direction(mw: number | null | undefined): Direction {
  if (mw == null || Math.abs(mw) < ZERO_FLOW_MW) return 'none';
  return mw > 0 ? 'export' : 'import';
}

/** Fingrid publishes some capacity directions as negative numbers (EE export is -1016 MW). */
export const magnitude = (v: number | null | undefined) => (v == null ? null : Math.abs(v));

export function borderStates(snapshot: Snapshot | null, now: Date): BorderState[] {
  return borders.map((border) => {
    const value = snapshot?.borders?.[border.code];
    const time = parseTime(value?.t);
    const capT = parseTime(value?.capT);
    const mw = value?.mw ?? null;
    return {
      border,
      mw,
      time,
      stale: isStale(time, FLOW_PERIOD_MIN, FLOW_POLL_MIN, now),
      exportCapMw: magnitude(value?.exportCapMw),
      importCapMw: magnitude(value?.importCapMw),
      capStale: border.hasCapacity && isStale(capT, CAP_PERIOD_MIN, CAP_POLL_MIN, now),
      direction: direction(mw),
    };
  });
}

export interface NetPosition {
  /** Positive = net export. */
  mw: number;
  shareOfConsumption: number | null;
  stale: boolean;
}

/** Sum of the mainland flows; the Åland cable does not cross Finland's own border. */
export function netPosition(states: BorderState[], consumptionMw: number | null | undefined): NetPosition | null {
  const counted = states.filter((s) => s.border.code !== 'AX_SE' && s.mw != null);
  if (counted.length === 0) return null;
  const mw = counted.reduce((sum, s) => sum + (s.mw ?? 0), 0);
  const share = consumptionMw && consumptionMw > 0 ? (Math.abs(mw) / consumptionMw) * 100 : null;
  return { mw, shareOfConsumption: share, stale: counted.some((s) => s.stale) };
}

/** Borders that read zero for all of the last 24 h and still do; shown as one "no flow" row. */
export function quietBorders(states: BorderState[], history24h: History | null): Set<string> {
  const quiet = new Set<string>();
  if (!history24h) return quiet;
  for (const s of states) {
    const values = history24h.series[flowKey(s.border.code)]?.v.filter((v): v is number => v != null) ?? [];
    if (values.length > 0 && values.every((v) => Math.abs(v) < ZERO_FLOW_MW) && s.direction === 'none') {
      quiet.add(s.border.code);
    }
  }
  return quiet;
}

/**
 * Fraction (0–1) of the link's size that the flow uses, or null. Fingrid's intraday capacity is
 * not used here: it is only what is left for intraday trade, so the flow often exceeds it.
 */
export function capacityUse(s: BorderState): number | null {
  const link = s.border.linkMw;
  if (s.mw == null || link == null || link <= 0) return null;
  return Math.min(1, Math.abs(s.mw) / link);
}
