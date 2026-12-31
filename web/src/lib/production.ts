import type { History, Snapshot } from './model';
import { FORECAST_KEYS, SERIES, productionTypes, type ProductionType } from './registry';
import { between, lastChange, points, valueAt, type Points } from './series';
import { reading } from './system';
import { isStale, parseTime } from './transfers';

/** Same rules as the app's domain/Production.kt. */
export interface ProductionRow {
  type: ProductionType;
  mw: number | null;
  time: Date | null;
  stale: boolean;
  /** Share of the sum of all types, in percent. */
  sharePct: number | null;
  changeMw: number | null;
  sparkline: Points;
  dayMinMw: number | null;
  dayMaxMw: number | null;
}

export interface ProductionSummary {
  /** Largest first. */
  rows: ProductionRow[];
  totalMw: number | null;
  fossilFreePct: number | null;
  /** Wind output against the wind capacity Fingrid uses in its forecast (dataset 268). */
  windOfCapacityPct: number | null;
}

/** Epoch seconds of the latest midnight in Finnish time. */
export function helsinkiMidnight(now: Date): number {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Europe/Helsinki',
    hour: 'numeric',
    minute: 'numeric',
    second: 'numeric',
    hourCycle: 'h23',
  }).formatToParts(now);
  const get = (type: string) => Number(parts.find((p) => p.type === type)?.value ?? 0);
  const sinceMidnight = get('hour') * 3600 + get('minute') * 60 + get('second');
  return Math.floor(now.getTime() / 1000) - sinceMidnight;
}

export function productionSummary(snapshot: Snapshot | null, history24h: History | null, now: Date): ProductionSummary {
  const nowS = Math.floor(now.getTime() / 1000);
  const midnight = helsinkiMidnight(now);
  const values = productionTypes.map((type) => snapshot?.production?.[type.key]?.mw ?? null);
  const present = values.filter((v): v is number => v != null);
  const total = present.length > 0 ? present.reduce((a, b) => a + b, 0) : null;

  const rows = productionTypes.map((type, i): ProductionRow => {
    const value = snapshot?.production?.[type.key];
    const time = parseTime(value?.t);
    // Forecasts reach into the future; only what is already past counts here.
    const p = between(points(history24h, type.series), 0, nowS);
    const today = between(p, midnight);
    const mw = values[i];
    return {
      type,
      mw,
      time,
      stale: isStale(time, type.periodMin, type.pollMin, now),
      sharePct: mw != null && total != null && total > 0 ? (mw / total) * 100 : null,
      changeMw: type.isForecast ? null : lastChange(p),
      sparkline: between(p, nowS - 6 * 3600),
      dayMinMw: today.v.length ? Math.min(...today.v) : null,
      dayMaxMw: today.v.length ? Math.max(...today.v) : null,
    };
  });
  rows.sort((a, b) => (b.mw ?? -1) - (a.mw ?? -1));

  const fossilFree = productionTypes.reduce((sum, type, i) => sum + (type.isFossilFree ? values[i] ?? 0 : 0), 0);
  const wind = snapshot?.production?.wind?.mw;
  const windCap = snapshot?.windCapacityMw;
  return {
    rows,
    totalMw: total,
    fossilFreePct: total != null && total > 0 ? (fossilFree / total) * 100 : null,
    windOfCapacityPct: wind != null && windCap != null && windCap > 0 ? (wind / windCap) * 100 : null,
  };
}

/**
 * A stacked area chart's layers: for each time, the cumulative top of each layer, bottom
 * first in [productionTypes] order. A series with a longer period (solar, 15 min) keeps its
 * last value until the next one; a gap of more than 30 minutes counts as zero.
 */
export interface Stacked {
  t: number[];
  /** One array per type, cumulative. */
  tops: number[][];
  /** The type's own values, for the tooltip. */
  own: (number | null)[][];
}

export function stack(history: History | null, from: number, to: number): Stacked {
  const series = productionTypes.map((type) => between(points(history, type.series), from, to));
  const times = [...new Set(series.flatMap((s) => s.t))].sort((a, b) => a - b);
  const tops: number[][] = [];
  const own: (number | null)[][] = [];
  let below = new Array<number>(times.length).fill(0);
  for (const s of series) {
    const values = times.map((x) => valueAt(s, x, 30 * 60));
    const top = times.map((_, i) => below[i] + Math.max(0, values[i] ?? 0));
    tops.push(top);
    own.push(values);
    below = top;
  }
  return { t: times, tops, own };
}

/**
 * Finland's reactors. Olkiluoto comes from TVO's website every few minutes; Loviisa from
 * ENTSO-E, hourly and about an hour late, so its values are older without being stale.
 * Same list and rules as the app's domain/Reactors.kt.
 */
export interface Reactor {
  code: string;
  series: string;
  nameFi: string;
  nameEn: string;
  /** Line colour in the reactor chart. */
  color: string;
  periodMin: number;
  pollMin: number;
}

export const reactors: Reactor[] = [
  { code: 'OL1', series: 'nuclear.OL1', nameFi: 'Olkiluoto 1', nameEn: 'Olkiluoto 1', color: '#F9A825', periodMin: 1, pollMin: 5 },
  { code: 'OL2', series: 'nuclear.OL2', nameFi: 'Olkiluoto 2', nameEn: 'Olkiluoto 2', color: '#EF6C00', periodMin: 1, pollMin: 5 },
  { code: 'OL3', series: 'nuclear.OL3', nameFi: 'Olkiluoto 3', nameEn: 'Olkiluoto 3', color: '#C62828', periodMin: 1, pollMin: 5 },
  { code: 'LO1', series: 'nuclear.LO1', nameFi: 'Loviisa 1', nameEn: 'Loviisa 1', color: '#1E88E5', periodMin: 60, pollMin: 60 },
  { code: 'LO2', series: 'nuclear.LO2', nameFi: 'Loviisa 2', nameEn: 'Loviisa 2', color: '#6A1B9A', periodMin: 60, pollMin: 60 },
];

export interface ReactorRow {
  reactor: Reactor;
  mw: number | null;
  time: Date | null;
  stale: boolean;
  sparkline: Points;
}

/**
 * One row per reactor in plant order. A reactor the server has never had a value for is left
 * out (ENTSO-E publishes no per-unit data for Finland, so Loviisa stays empty for now).
 */
export function reactorRows(snapshot: Snapshot | null, history24h: History | null, now: Date): ReactorRow[] {
  const units = snapshot?.nuclearUnits;
  if (!units) return [];
  const nowS = Math.floor(now.getTime() / 1000);
  return reactors.filter((reactor) => units[reactor.code]?.mw != null || units[reactor.code]?.t != null).map((reactor) => {
    const time = parseTime(units[reactor.code]?.t);
    return {
      reactor,
      mw: units[reactor.code]?.mw ?? null,
      time,
      stale: isStale(time, reactor.periodMin, reactor.pollMin, now),
      sparkline: between(points(history24h, reactor.series), nowS - 24 * 3600, nowS),
    };
  });
}

/** Lowest and highest forecast value from [nowS] to [hours] ahead, or null when the forecast does not reach past now. */
export function forecastRange(history: History | null, key: string, nowS: number, hours: number): { min: number; max: number } | null {
  const p = between(points(history, key), nowS, nowS + hours * 3600);
  if (p.v.length === 0) return null;
  return { min: Math.min(...p.v), max: Math.max(...p.v) };
}

/**
 * How far wind output is above (+) or below (−) Fingrid's forecast, in MW. The measurement is
 * compared with the forecast for the 15-minute period it was taken in; null when either is
 * missing or the measurement is stale.
 */
export function windVsForecast(snapshot: Snapshot | null, history: History | null, now: Date): number | null {
  const wind = productionSummary(snapshot, null, now).rows.find((r) => r.type.key === 'wind');
  if (!wind || wind.mw == null || !wind.time || wind.stale) return null;
  const forecast = valueAt(points(history, FORECAST_KEYS.wind), wind.time.getTime() / 1000, 15 * 60);
  return forecast == null ? null : wind.mw - forecast;
}

/** How far consumption is above (+) or below (−) Fingrid's consumption forecast, in MW, by the same rules as [windVsForecast]. */
export function consumptionVsForecast(snapshot: Snapshot | null, history: History | null, now: Date): number | null {
  const consumption = reading(snapshot, SERIES.consumption, now);
  if (consumption.value == null || !consumption.time || consumption.stale) return null;
  const forecast = valueAt(points(history, FORECAST_KEYS.consumption), consumption.time.getTime() / 1000, 15 * 60);
  return forecast == null ? null : consumption.value - forecast;
}
