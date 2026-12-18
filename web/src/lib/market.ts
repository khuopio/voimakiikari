import type { Points } from './series';
import { helsinkiMidnight } from './production';
import { VAT } from './registry';

export type PriceUnit = 'eurMwh' | 'cKwh';

/** The price unit and VAT choice from the Market view, also used by the control room. */
export interface PriceSettings {
  unit: PriceUnit;
  vat: boolean;
}

const PRICE_STORAGE = 'voimakiikari.price';

export function loadPriceSettings(): PriceSettings {
  try {
    const s = JSON.parse(localStorage.getItem(PRICE_STORAGE) ?? '');
    if ((s.unit === 'eurMwh' || s.unit === 'cKwh') && typeof s.vat === 'boolean') return { unit: s.unit, vat: s.vat };
  } catch {
    // First visit or private mode.
  }
  return { unit: 'cKwh', vat: true };
}

export function savePriceSettings(s: PriceSettings) {
  try {
    localStorage.setItem(PRICE_STORAGE, JSON.stringify(s));
  } catch {
    // Not kept.
  }
}

/** Converts a €/MWh price for display: c/kWh is €/MWh ÷ 10, and VAT is added on request. */
export function convertPrice(eurMwh: number, unit: PriceUnit, withVat: boolean): number {
  const base = unit === 'cKwh' ? eurMwh / 10 : eurMwh;
  return withVat ? base * (1 + VAT) : base;
}

export interface PricePeriod {
  start: number;
  end: number;
  eurMwh: number;
}

export interface PriceDay {
  /** Epoch seconds of midnight in Finnish time. */
  midnight: number;
  periods: PricePeriod[];
  low: number | null;
  high: number | null;
  average: number | null;
}

/**
 * Splits day-ahead prices into today and tomorrow in Finnish time. Each price holds until the
 * next one (15 minutes or an hour); the last one of a day holds to its usual length.
 */
export function priceDays(prices: Points, now: Date): { today: PriceDay; tomorrow: PriceDay } {
  const today = helsinkiMidnight(now);
  // The next midnight: 24 h later, or 23 or 25 h on a daylight saving change.
  const tomorrow = helsinkiMidnight(new Date((today + 27 * 3600) * 1000));
  const after = helsinkiMidnight(new Date((tomorrow + 27 * 3600) * 1000));
  const step = prices.t.length > 1 ? Math.min(...prices.t.slice(1).map((t, i) => t - prices.t[i])) : 3600;
  const all: PricePeriod[] = prices.t.map((t, i) => ({
    start: t,
    end: i + 1 < prices.t.length ? Math.min(prices.t[i + 1], t + step) : t + step,
    eurMwh: prices.v[i],
  }));
  const day = (from: number, to: number): PriceDay => {
    const periods = all.filter((p) => p.start >= from && p.start < to);
    const values = periods.map((p) => p.eurMwh);
    // A time-weighted average, so mixed 15-minute and hourly data still averages right.
    const seconds = periods.reduce((s, p) => s + (p.end - p.start), 0);
    const weighted = periods.reduce((s, p) => s + p.eurMwh * (p.end - p.start), 0);
    return {
      midnight: from,
      periods,
      low: values.length ? Math.min(...values) : null,
      high: values.length ? Math.max(...values) : null,
      average: seconds > 0 ? weighted / seconds : null,
    };
  };
  return { today: day(today, tomorrow), tomorrow: day(tomorrow, after) };
}

/** The period that contains [now], if any. */
export function currentPeriod(day: PriceDay, now: Date): PricePeriod | null {
  const s = now.getTime() / 1000;
  return day.periods.find((p) => p.start <= s && s < p.end) ?? null;
}
