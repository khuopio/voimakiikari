/** The cache server's documents, as described in server/README.md. Every field may be missing. */

export interface BorderValue {
  link?: string | null;
  mw?: number | null;
  t?: string | null;
  exportCapMw?: number | null;
  importCapMw?: number | null;
  capT?: string | null;
}

export interface FeedStatus {
  state?: string | null;
  staleDatasets?: number | null;
  pausedUntil?: string | null;
  lastSuccess?: string | null;
}

export interface Snapshot {
  time?: string | null;
  generatedAt?: string | null;
  gridState?: string | null;
  consumptionMw?: number | null;
  productionMw?: number | null;
  netImportMw?: number | null;
  windCapacityMw?: number | null;
  frequencyHz?: number | null;
  kineticEnergyGws?: number | null;
  regulationUpMw?: number | null;
  regulationDownMw?: number | null;
  co2Consumed?: number | null;
  co2Produced?: number | null;
  boilersMw?: number | null;
  batteryMw?: number | null;
  batteryDischargeMw?: number | null;
  batteryCapacityMw?: number | null;
  temperatureOulu?: number | null;
  temperatureRovaniemi?: number | null;
  prices?: Prices | null;
  timestamps?: Record<string, string | null>;
  production?: Record<string, { mw?: number | null; t?: string | null; estimate?: boolean }>;
  /** Individual reactors by unit code (OL1–OL3 from TVO, LO1–LO2 from ENTSO-E); absent from older servers. */
  nuclearUnits?: Record<string, { mw?: number | null; t?: string | null }> | null;
  borders?: Record<string, BorderValue>;
  source?: string | null;
  serverStatus?: { status?: string | null; fingrid?: FeedStatus | null; entsoe?: FeedStatus | null } | null;
  /** Production outages in force now, from ENTSO-E; absent from older servers or without an ENTSO-E key. */
  outages?: OutageSummary | null;
  /** Such as `0.1.0+a1b2c3d (2026-12-18)`; `dev` for a server built outside deploy.sh. */
  serverVersion?: string | null;
}

export interface PriceValue {
  eurMwh?: number | null;
  t?: string | null;
}

export interface Prices {
  dayAheadEurMwh?: number | null;
  dayAheadT?: string | null;
  /** FCR-N balancing energy down-regulation price (Fingrid 420). */
  imbalance420?: PriceValue | null;
  /** FCR-N balancing energy up-regulation price (Fingrid 421). */
  imbalance421?: PriceValue | null;
}

export interface HistorySeries {
  id?: number;
  key?: string;
  unit?: string;
  kind?: string;
  /** Epoch seconds of period starts. */
  t: number[];
  v: (number | null)[];
}

export interface History {
  from?: string;
  to?: string;
  resolution?: string;
  series: Record<string, HistorySeries>;
}

export type HistoryRange = '6h' | '24h' | '7d';
export const HISTORY_RANGES: HistoryRange[] = ['6h', '24h', '7d'];

/** One REMIT outage of a Finnish production or generation unit (server/…/Outages.kt). */
export interface Outage {
  id: string;
  unit?: string | null;
  plant?: string | null;
  /** nuclear, hydro, wind, solar, biomass, coal, gas, oil, peat, storage or other. */
  fuel?: string | null;
  installedMw?: number | null;
  /** Out of service right now; null when the outage has not started. */
  unavailableMw?: number | null;
  maxUnavailableMw?: number | null;
  planned?: boolean | null;
  active?: boolean | null;
  start?: string | null;
  end?: string | null;
  reason?: string | null;
}

export interface OutageSummary {
  unavailableMw?: number | null;
  unplannedMw?: number | null;
  count?: number | null;
  updated?: string | null;
  active?: Outage[] | null;
  /** Border transmission outages in force now. */
  transmission?: TransmissionOutage[] | null;
}

/** A transmission outage on a Finnish border, one direction (server/…/TransmissionOutages.kt). */
export interface TransmissionOutage {
  id: string;
  /** SE1, SE3, EE or NO. */
  border?: string | null;
  /** export = from Finland, import = into Finland. */
  direction?: 'export' | 'import' | string | null;
  assets?: string[] | null;
  /** ac, dc, substation or transformer. */
  assetType?: string | null;
  /** Capacity still available in this direction now; null when the outage has not started. */
  availableMw?: number | null;
  minAvailableMw?: number | null;
  planned?: boolean | null;
  active?: boolean | null;
  start?: string | null;
  end?: string | null;
  reason?: string | null;
}

/** A series before and after a frequency event, in MW. */
export interface SeriesChange {
  key: string;
  beforeMw: number;
  afterMw: number;
}

/** An unplanned outage in the Nordic countries or on their links that began around a frequency event. */
export interface NordicOutage {
  /** A bidding zone such as SE3, or a link such as NO2–DE. */
  place: string;
  name: string;
  /** Null for a link: its message does not tell what was lost. */
  mw?: number | null;
  link?: boolean;
  start?: string | null;
  reason?: string | null;
}

export interface NordicSchedule {
  checkedAt?: string | null;
  /** Change of the scheduled net export; null when no link had a schedule. */
  netChangeMw?: number | null;
  /** Where the size of the change falls among the [of] quarter-hour changes around it, 1 the biggest. */
  rank?: number | null;
  of?: number | null;
  /** Net export per link, biggest change first. */
  links: { name: string; beforeMw: number; afterMw: number }[];
  missing?: string[];
}

/** Frequency outside 49.9–50.1 Hz, or a sudden jump (server/…/FrequencyEvents.kt). */
export interface FrequencyEvent {
  start: string;
  end: string;
  /** False while the readings after the event are still coming in. */
  settled?: boolean;
  /** One-minute readings outside the band; 0 for a jump inside it. */
  readingsOutside?: number;
  direction: 'over' | 'under';
  extremeHz: number;
  sudden?: boolean;
  /** The readings around the change that the figures below explain. */
  change?: { from: string; fromHz: number; to: string; toHz: number } | null;
  marketBoundary?: 'day' | 'hour' | 'quarter' | null;
  kineticEnergyGws?: number | null;
  cause?: 'finland' | 'partly' | 'elsewhere' | 'unknown';
  /** How much more (or less) Finland fed the Nordic grid, positive when it pushed frequency the way it went. */
  finlandMw?: number | null;
  /** The imbalance it takes at least to move the frequency this much. */
  neededMw?: number | null;
  changes?: SeriesChange[];
  /** Null until ENTSO-E has been asked. */
  nordic?: { checkedAt?: string | null; queries?: number; failed?: number; outages: NordicOutage[] } | null;
  /** How the schedules of the links out of the Nordic area changed then; null if not asked or not at a market period change. */
  schedule?: NordicSchedule | null;
}

export interface EventList {
  generatedAt?: string | null;
  days?: number | null;
  events: FrequencyEvent[];
}

export interface OutageList {
  generatedAt?: string | null;
  updated?: string | null;
  days?: number | null;
  alertMw?: number | null;
  outages: Outage[];
  transmissionUpdated?: string | null;
  transmission?: TransmissionOutage[] | null;
}
