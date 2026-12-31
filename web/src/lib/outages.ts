import type { Outage, Snapshot, TransmissionOutage } from './model';
import { reactors, type Reactor } from './production';

/** Unplanned outages at least this big raise an alert (the server's OutageJson.ALERT_MW). */
export const OUTAGE_ALERT_MW = 300;

/** Fuel codes from the server, with the name the apps show. Same list as the app's domain/Outages.kt. */
export const FUEL_NAMES: Record<string, { fi: string; en: string }> = {
  nuclear: { fi: 'Ydinvoima', en: 'Nuclear' },
  hydro: { fi: 'Vesivoima', en: 'Hydro' },
  wind: { fi: 'Tuulivoima', en: 'Wind' },
  solar: { fi: 'Aurinkovoima', en: 'Solar' },
  biomass: { fi: 'Biopolttoaineet', en: 'Biomass' },
  coal: { fi: 'Kivihiili', en: 'Coal' },
  gas: { fi: 'Maakaasu', en: 'Gas' },
  oil: { fi: 'Öljy', en: 'Oil' },
  peat: { fi: 'Turve', en: 'Peat' },
  storage: { fi: 'Varastointi', en: 'Storage' },
  other: { fi: 'Muu', en: 'Other' },
};

export function fuelName(fuel: string | null | undefined, lang: 'fi' | 'en'): string {
  return (FUEL_NAMES[fuel ?? 'other'] ?? FUEL_NAMES.other)[lang];
}

/** Wind and solar outages (icing, for one) alert in yellow: their output depends on the weather anyway. */
const WEATHER_FUELS = new Set(['wind', 'solar']);

/** Fuels burnt in thermal plants. A message names only the fuel, so it can't be told which thermal row a unit is on. */
export const THERMAL_FUELS = ['biomass', 'coal', 'gas', 'oil', 'peat', 'other'];
const TYPE_FUELS: Record<string, string[]> = {
  nuclear: ['nuclear'],
  wind: ['wind'],
  hydro: ['hydro'],
  solar: ['solar'],
  districtHeating: THERMAL_FUELS,
  industrial: THERMAL_FUELS,
  reserveAndSmall: THERMAL_FUELS,
  peakLoad: THERMAL_FUELS,
};

/** The outage fuels that can belong to a "production by type" row. */
export const fuelsOfType = (typeKey: string): string[] => TYPE_FUELS[typeKey] ?? [];

/** Whether an outage is of one of [fuels]; no fuel counts as other, and no list takes every outage. */
export const hasFuel = (o: Outage, fuels: string[] | null | undefined): boolean => !fuels || fuels.includes(o.fuel ?? 'other');

export type OutageLevel = 'red' | 'yellow';

/** Red for an unplanned outage, yellow for an unplanned wind or solar one; null when planned. */
export function outageLevel(o: Outage): OutageLevel | null {
  if (o.planned !== false) return null;
  return WEATHER_FUELS.has(o.fuel ?? '') ? 'yellow' : 'red';
}

/** Unplanned outages in force now of at least [OUTAGE_ALERT_MW], red ones first, then by size. */
export function outageAlerts(snapshot: Snapshot | null | undefined): Outage[] {
  return (snapshot?.outages?.active ?? [])
    .filter((o) => o.planned === false && (o.unavailableMw ?? 0) >= OUTAGE_ALERT_MW)
    .sort((a, b) => (outageLevel(a) === outageLevel(b) ? (b.unavailableMw ?? 0) - (a.unavailableMw ?? 0) : outageLevel(a) === 'red' ? -1 : 1));
}

/** Outages in force now that can belong to a production type row, and whether any of them is a red one. */
export function typeOutages(snapshot: Snapshot | null | undefined, typeKey: string): { count: number; red: boolean } {
  const fuels = fuelsOfType(typeKey);
  const hits = (snapshot?.outages?.active ?? []).filter((o) => hasFuel(o, fuels));
  return { count: hits.length, red: hits.some((o) => outageLevel(o) === 'red') };
}

/** The alert's colour: red if any alerting outage is red, else yellow. */
export function alertLevel(alerts: Outage[]): OutageLevel | null {
  if (alerts.length === 0) return null;
  return alerts.some((o) => outageLevel(o) === 'red') ? 'red' : 'yellow';
}

const REACTOR_NAME = /(olkiluoto|loviisa|\b(?:ol|lo))[\s_-]*([123])\b/i;

/** The reactor an outage is about, matched by unit name ("Olkiluoto 3", "OL3", "LOVIISA_2"). */
export function reactorOf(o: Outage): Reactor | null {
  const m = REACTOR_NAME.exec(o.unit ?? '');
  if (!m) return null;
  const prefix = m[1].toLowerCase().startsWith('o') ? 'OL' : 'LO';
  return reactors.find((r) => r.code === prefix + m[2]) ?? null;
}

/** The outage in force now for each reactor code, the biggest if there are several. */
export function reactorOutages(snapshot: Snapshot | null | undefined): Map<string, Outage> {
  const out = new Map<string, Outage>();
  for (const o of snapshot?.outages?.active ?? []) {
    const r = reactorOf(o);
    if (!r) continue;
    const had = out.get(r.code);
    if (!had || (o.unavailableMw ?? 0) > (had.unavailableMw ?? 0)) out.set(r.code, o);
  }
  return out;
}

export interface OutageGroups {
  active: Outage[];
  upcoming: Outage[];
}

/** Active outages biggest first, then the upcoming ones by start time. */
export function groupOutages(list: Outage[], now: Date): OutageGroups {
  const nowMs = now.getTime();
  const startMs = (o: Outage) => (o.start ? Date.parse(o.start) : Number.NaN);
  const endMs = (o: Outage) => (o.end ? Date.parse(o.end) : Number.NaN);
  const live = list.filter((o) => !(endMs(o) <= nowMs));
  const active = live.filter((o) => startMs(o) <= nowMs).sort((a, b) => (b.unavailableMw ?? 0) - (a.unavailableMw ?? 0));
  const upcoming = live.filter((o) => startMs(o) > nowMs).sort((a, b) => startMs(a) - startMs(b));
  return { active, upcoming };
}

/** The display name: the unit, with its plant when that adds something. */
export function outageName(o: Outage): string {
  const unit = o.unit ?? '?';
  return o.plant && !unit.toLowerCase().includes(o.plant.toLowerCase()) ? `${unit} (${o.plant})` : unit;
}

export interface TransmissionGroups {
  active: TransmissionOutage[];
  upcoming: TransmissionOutage[];
}

/** Active border outages, then upcoming ones by start; ended ones dropped. Border order as given. */
export function groupTransmission(list: TransmissionOutage[], now: Date): TransmissionGroups {
  const nowMs = now.getTime();
  const startMs = (o: TransmissionOutage) => (o.start ? Date.parse(o.start) : Number.NaN);
  const live = list.filter((o) => !(o.end && Date.parse(o.end) <= nowMs));
  return {
    active: live.filter((o) => startMs(o) <= nowMs),
    upcoming: live.filter((o) => startMs(o) > nowMs).sort((a, b) => startMs(a) - startMs(b)),
  };
}

/** Border outages in force now, by border code. */
export function borderOutages(snapshot: Snapshot | null | undefined): Map<string, TransmissionOutage[]> {
  const out = new Map<string, TransmissionOutage[]>();
  for (const o of snapshot?.outages?.transmission ?? []) {
    if (!o.border) continue;
    out.set(o.border, [...(out.get(o.border) ?? []), o]);
  }
  return out;
}
