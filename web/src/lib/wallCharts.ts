import type { ChartLine } from '../components/TimeChart.svelte';
import { formatNumber } from './format';
import { borderName, localName, t } from './i18n.svelte';
import type { History, HistoryRange } from './model';
import { reactors } from './production';
import { borders, flowKey, CONSUMPTION_KEY, FORECAST_KEYS, PRICE_KEYS, PRODUCTION_KEY, REGULATION_KEYS, SERIES, type ProductionType } from './registry';
import { between, points, type Points } from './series';
import { INERTIA_LOW_GWS, INERTIA_VERY_LOW_GWS, NORMAL_FREQUENCY, regulation } from './system';

/** The control room's charts, defined once for the small tile and the window that enlarges it. */

export const COLORS = {
  consumption: '#E65100',
  production: '#1565C0',
  frequency: '#00838F',
  kinetic: '#5E35B1',
  wind: '#0288D1',
  boilers: '#D84315',
  up: '#2E7D32',
  down: '#C62828',
  charging: '#3949AB',
  discharging: '#00897B',
  price: '#E08E00',
};

export const RANGE_HOURS: Record<HistoryRange, number> = { '6h': 6, '24h': 24, '7d': 168 };
/** How far past now an enlarged chart with a forecast reaches; 24 h is as on the tile. */
export const AHEAD_HOURS: Record<HistoryRange, number> = { '6h': 3, '24h': 8, '7d': 24 };

/** Epoch seconds: the x range, now, and where a forecast line starts. */
export interface Span {
  from: number;
  now: number;
  to: number;
  forecastFrom: number;
}

/** TimeChart settings that do not depend on the chart's size or range. */
export interface ChartStyle {
  unit?: string;
  format?: (v: number, lang: string) => string;
  band?: [number, number];
  thresholds?: { value: number; color: string }[];
  yMin?: number;
  minRange?: number;
  stepped?: boolean;
  zeroLine?: boolean;
}

export interface WallChart {
  title: string;
  /** Series to load for the enlarged chart. */
  keys: string[];
  /** What lies past now: nothing, a forecast, or prices up to the last published one. */
  future?: 'forecast' | 'prices';
  style: ChartStyle;
  lines: (h: History | null, s: Span) => ChartLine[];
}

export type WallChartId =
  | 'consProd' | 'wind' | 'boilers' | 'batteries' | 'frequency' | 'inertia'
  | 'dayAhead' | 'transfers' | 'regulation' | 'fcrn' | 'reactors';

/** How prices are shown: the unit and VAT chosen on the Market view. */
export interface PriceDisplay {
  convert: (eurMwh: number) => number;
  unit: string;
  decimals: number;
  /** For the axis of the small balancing price chart. */
  axisDecimals: number;
}

export function wallCharts(price: PriceDisplay): Record<WallChartId, WallChart> {
  const toLine = (key: string, label: string, color: string, p: Points, dashed = false): ChartLine => ({ key, label, color, t: p.t, v: p.v, dashed });
  const measured = (h: History | null, key: string, label: string, color: string, s: Span) =>
    toLine(key, label, color, between(points(h, key), s.from, s.now));
  const forecast = (h: History | null, key: string, color: string, s: Span) =>
    toLine(key, t('forecast'), color + '99', between(points(h, key), s.forecastFrom, s.to), true);
  const prices = (h: History | null, key: string, label: string, color: string, from: number, to: number) => {
    const p = between(points(h, key), from, to);
    return toLine(key, label, color, { t: p.t, v: p.v.map(price.convert) });
  };
  const priceFormat = (decimals: number) => (v: number, l: string) => formatNumber(v, l as 'fi' | 'en', decimals);

  return {
    consProd: {
      title: t('chartConsProd'),
      keys: [CONSUMPTION_KEY, PRODUCTION_KEY, FORECAST_KEYS.consumption],
      future: 'forecast',
      style: {},
      lines: (h, s) => [
        measured(h, CONSUMPTION_KEY, t('consumption'), COLORS.consumption, s),
        measured(h, PRODUCTION_KEY, t('production'), COLORS.production, s),
        forecast(h, FORECAST_KEYS.consumption, COLORS.consumption, s),
      ],
    },
    wind: {
      title: t('chartWind'),
      keys: ['prod.wind', FORECAST_KEYS.wind],
      future: 'forecast',
      style: { yMin: 0 },
      lines: (h, s) => [measured(h, 'prod.wind', t('measured'), COLORS.wind, s), forecast(h, FORECAST_KEYS.wind, COLORS.wind, s)],
    },
    boilers: {
      title: t('electricBoilers'),
      keys: [SERIES.boilers.key],
      style: { yMin: 0, minRange: 50 },
      lines: (h, s) => [measured(h, SERIES.boilers.key, t('electricBoilers'), COLORS.boilers, s)],
    },
    batteries: {
      title: t('batteries'),
      keys: [SERIES.charging.key, SERIES.discharging.key],
      style: { yMin: 0, minRange: 50 },
      lines: (h, s) => [
        measured(h, SERIES.charging.key, t('batteryCharging'), COLORS.charging, s),
        measured(h, SERIES.discharging.key, t('batteryDischarging'), COLORS.discharging, s),
      ],
    },
    frequency: {
      title: t('chartFrequency'),
      keys: [SERIES.frequency.key],
      style: { unit: 'Hz', format: priceFormat(2), band: NORMAL_FREQUENCY, minRange: 0.2 },
      lines: (h, s) => [measured(h, SERIES.frequency.key, t('frequency'), COLORS.frequency, s)],
    },
    inertia: {
      title: t('chartInertia'),
      keys: [SERIES.kinetic.key],
      style: {
        unit: 'GWs',
        minRange: 20,
        thresholds: [
          { value: INERTIA_LOW_GWS, color: '--warn' },
          { value: INERTIA_VERY_LOW_GWS, color: '--import' },
        ],
      },
      lines: (h, s) => [measured(h, SERIES.kinetic.key, t('kineticEnergy'), COLORS.kinetic, s)],
    },
    dayAhead: {
      title: t('dayAheadTitle'),
      keys: [PRICE_KEYS.dayAhead],
      future: 'prices',
      style: { unit: price.unit, format: priceFormat(price.decimals), stepped: true, zeroLine: true },
      lines: (h, s) => [prices(h, PRICE_KEYS.dayAhead, t('dayAheadTitle'), COLORS.price, s.from, s.to)],
    },
    transfers: {
      // Positive is export from Finland, as on the Transfers view.
      title: t('chartTransfers'),
      keys: borders.map((b) => flowKey(b.code)),
      style: { zeroLine: true },
      lines: (h, s) => borders.map((b) => measured(h, flowKey(b.code), borderName(b), b.color, s)).filter((l) => l.t.length > 0),
    },
    regulation: {
      title: t('chartRegulation'),
      keys: Object.values(REGULATION_KEYS),
      style: { yMin: 0, minRange: 50, stepped: true },
      lines: (h, s) => {
        const reg = regulation(h);
        return [
          toLine('up', t('regulationUp'), COLORS.up, between(reg.up, s.from, s.now)),
          toLine('down', t('regulationDown'), COLORS.down, between(reg.down, s.from, s.now)),
        ];
      },
    },
    fcrn: {
      title: t('chartFcrn'),
      keys: [PRICE_KEYS.fcrnUp, PRICE_KEYS.fcrnDown],
      style: { unit: price.unit, format: priceFormat(price.axisDecimals), stepped: true, zeroLine: true },
      lines: (h, s) => [
        prices(h, PRICE_KEYS.fcrnUp, t('fcrnUp'), COLORS.up, s.from, s.now),
        prices(h, PRICE_KEYS.fcrnDown, t('fcrnDown'), COLORS.down, s.from, s.now),
      ],
    },
    reactors: {
      title: t('chartReactors'),
      keys: reactors.map((r) => r.series),
      style: { yMin: 0, minRange: 100 },
      lines: (h, s) => reactors.map((r) => measured(h, r.series, localName(r), r.color, s)).filter((l) => l.t.length > 0),
    },
  };
}

/** One production type's chart, opened from its row. Wind has its own chart with the forecast above. */
export function productionChart(type: ProductionType): WallChart {
  const line = (h: History | null, from: number, to: number) => between(points(h, type.series), from, to);
  const own = (h: History | null, s: Span): ChartLine => ({ key: type.key, label: localName(type), color: type.color, ...line(h, s.from, s.now) });
  return {
    title: localName(type),
    keys: [type.series],
    future: type.isForecast ? 'forecast' : undefined,
    style: { yMin: 0, minRange: 50 },
    lines: (h, s) =>
      type.isForecast
        ? [own(h, s), { key: 'forecast', label: t('forecast'), color: type.color + '99', dashed: true, ...line(h, s.now - 900, s.to) }]
        : [own(h, s)],
  };
}

/** The x range of an enlarged chart. Prices reach to the end of the last published period, except in the 6 h close-up. */
export function chartSpan(chart: WallChart, range: HistoryRange, now: number, h: History | null): Span {
  const from = now - RANGE_HOURS[range] * 3600;
  let to = chart.future ? now + AHEAD_HOURS[range] * 3600 : now;
  if (chart.future === 'prices') {
    const last = points(h, PRICE_KEYS.dayAhead).t.at(-1);
    const end = last == null ? now : Math.max(now, last + 900);
    to = range === '6h' ? Math.min(to, end) : end;
  }
  return { from, now, to, forecastFrom: from };
}
