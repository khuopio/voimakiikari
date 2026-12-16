import type { Lang } from './i18n.svelte';

const TZ = 'Europe/Helsinki';
const locale = (lang: Lang) => (lang === 'fi' ? 'fi-FI' : 'en-GB');

export function formatMw(value: number, lang: Lang): string {
  return new Intl.NumberFormat(locale(lang), { maximumFractionDigits: 0 }).format(Math.round(value));
}

export function formatPercent(value: number, lang: Lang): string {
  return new Intl.NumberFormat(locale(lang), { maximumFractionDigits: value < 10 ? 1 : 0 }).format(value);
}

/** Clock time in Finnish time, with the date when it is not today. */
export function formatTime(d: Date, lang: Lang, now = new Date()): string {
  const day = (x: Date) => x.toLocaleDateString('en-CA', { timeZone: TZ });
  const time = d.toLocaleTimeString(locale(lang), { timeZone: TZ, hour: '2-digit', minute: '2-digit' });
  if (day(d) === day(now)) return time;
  const date = d.toLocaleDateString(locale(lang), { timeZone: TZ, day: 'numeric', month: 'numeric' });
  return `${date} ${time}`;
}

/** A 3-minute change with its sign: +12, −8 or ±0. */
export function formatChange(mw: number, lang: Lang): string {
  const sign = mw >= 0.5 ? '+' : mw <= -0.5 ? '−' : '±';
  return sign + formatMw(Math.abs(mw), lang);
}
