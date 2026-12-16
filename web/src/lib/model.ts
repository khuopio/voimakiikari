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
  timestamps?: Record<string, string | null>;
  production?: Record<string, { mw?: number | null; t?: string | null; estimate?: boolean }>;
  borders?: Record<string, BorderValue>;
  source?: string | null;
  serverStatus?: { status?: string | null; fingrid?: FeedStatus | null; entsoe?: FeedStatus | null } | null;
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
