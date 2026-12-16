import type { History, Snapshot } from './model';
import { borders, CONSUMPTION_KEY, flowKey, GRID_STATE_POLL_MIN, PRODUCTION_KEY, SYSTEM_PERIOD_MIN, SYSTEM_POLL_MIN } from './registry';
import { lastChange, points, valueAt, type Points } from './series';
import { borderStates, direction, isStale, netPosition, parseTime } from './transfers';

/** A headline number with its age and its change over the last period. */
export interface Metric {
  mw: number | null;
  time: Date | null;
  stale: boolean;
  changeMw: number | null;
}

export interface StatusSummary {
  gridState: string | null;
  gridStateStale: boolean;
  consumption: Metric;
  production: Metric;
  /** Positive = net import into Finland, from the border flows. */
  netImport: Metric;
}

/** Flows that cross Finland's own border (the Åland cable does not). */
export const MAINLAND_FLOW_KEYS = borders.filter((b) => b.code !== 'AX_SE').map((b) => flowKey(b.code));

/**
 * Net import over time: minus the sum of the mainland flows at each time where every flow
 * that has data has a value. Built from the flows, like the Transfers view, so both agree.
 */
export function netImportSeries(history: History | null): Points {
  const flows = MAINLAND_FLOW_KEYS.map((k) => points(history, k)).filter((p) => p.t.length > 0);
  if (flows.length === 0) return { t: [], v: [] };
  const longest = flows.reduce((a, b) => (b.t.length > a.t.length ? b : a));
  const t: number[] = [];
  const v: number[] = [];
  for (const x of longest.t) {
    let sum = 0;
    let complete = true;
    for (const f of flows) {
      const y = valueAt(f, x, 0);
      if (y == null) {
        complete = false;
        break;
      }
      sum += y;
    }
    if (complete) {
      t.push(x);
      v.push(-sum);
    }
  }
  return { t, v };
}

function metric(key: string, value: number | null | undefined, time: string | null | undefined, history: History | null, now: Date): Metric {
  const t = parseTime(time);
  return {
    mw: value ?? null,
    time: t,
    stale: isStale(t, SYSTEM_PERIOD_MIN, SYSTEM_POLL_MIN, now),
    changeMw: lastChange(points(history, key)),
  };
}

export function statusSummary(snapshot: Snapshot | null, history: History | null, now: Date): StatusSummary {
  const stamps = snapshot?.timestamps ?? {};
  const states = borderStates(snapshot, now);
  const net = netPosition(states, null);
  const gridTime = parseTime(stamps.gridState);
  const times = states.map((s) => s.time).filter((d): d is Date => d != null);
  return {
    gridState: snapshot?.gridState ?? null,
    gridStateStale: isStale(gridTime, SYSTEM_PERIOD_MIN, GRID_STATE_POLL_MIN, now),
    consumption: metric(CONSUMPTION_KEY, snapshot?.consumptionMw, stamps.consumptionMw, history, now),
    production: metric(PRODUCTION_KEY, snapshot?.productionMw, stamps.productionMw, history, now),
    netImport: {
      mw: net ? (direction(net.mw) === 'none' ? 0 : -net.mw) : null,
      time: times.length ? new Date(Math.max(...times.map((d) => d.getTime()))) : null,
      stale: net?.stale ?? false,
      changeMw: lastChange(netImportSeries(history)),
    },
  };
}
