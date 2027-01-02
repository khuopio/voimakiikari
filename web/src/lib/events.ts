import type { FrequencyEvent, SeriesChange } from './model';
import { borders, productionTypes } from './registry';

/** Changes smaller than this are not worth naming. */
const MIN_CHANGE_MW = 30;

const NAMED = new Set(['sys.consumption', ...borders.map((b) => `flow.${b.code}`), ...productionTypes.map((p) => p.series)]);

export const changeMw = (c: SeriesChange): number => c.afterMw - c.beforeMw;

/** The biggest changes in Finland over an event. Total production is left out, since its parts are listed. */
export function topChanges(e: FrequencyEvent, count = 3): SeriesChange[] {
  return (e.changes ?? [])
    .filter((c) => NAMED.has(c.key) && Math.abs(changeMw(c)) >= MIN_CHANGE_MW)
    .sort((a, b) => Math.abs(changeMw(b)) - Math.abs(changeMw(a)))
    .slice(0, count);
}

/** Events that were still going on or began within [hours] before [now]. */
export function recentEvents(events: FrequencyEvent[], now: Date, hours = 24): FrequencyEvent[] {
  const from = now.getTime() - hours * 3600_000;
  return events.filter((e) => Date.parse(e.end) >= from);
}

/** Whether the scheduled change is at least the imbalance the deviation takes; null when either is unknown. */
export function scheduleIsBig(e: FrequencyEvent): boolean | null {
  const net = e.schedule?.netChangeMw;
  return net == null || e.neededMw == null ? null : Math.abs(net) >= e.neededMw;
}

/** Finland's share and the power needed are estimates, so they are shown to the nearest 10 MW. */
export const roundTens = (mw: number): number => Math.round(mw / 10) * 10;
