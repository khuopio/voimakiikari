/**
 * The part of the dataset registry (shared/registry/Registry.kt) that the web app needs.
 * Keep it in step with the Kotlin registry when borders change.
 */

export type LinkType = 'AC' | 'DC' | 'NONE';

export interface Border {
  code: string;
  nameFi: string;
  nameEn: string;
  link: LinkType;
  /** Fingrid dataset of the flow; all flows are 3-minute series polled every 3 minutes. */
  flowId: number;
  hasCapacity: boolean;
  color: string;
}

export const borders: Border[] = [
  { code: 'SE1', nameFi: 'Pohjois-Ruotsi', nameEn: 'Northern Sweden', link: 'AC', flowId: 87, hasCapacity: true, color: '#2E7D32' },
  { code: 'SE3', nameFi: 'Keski-Ruotsi', nameEn: 'Central Sweden', link: 'DC', flowId: 89, hasCapacity: true, color: '#1565C0' },
  { code: 'EE', nameFi: 'Viro', nameEn: 'Estonia', link: 'DC', flowId: 180, hasCapacity: true, color: '#6A1B9A' },
  { code: 'NO', nameFi: 'Norja', nameEn: 'Norway', link: 'AC', flowId: 187, hasCapacity: false, color: '#C62828' },
  { code: 'AX_SE', nameFi: 'Ahvenanmaa–Ruotsi', nameEn: 'Åland–Sweden', link: 'AC', flowId: 90, hasCapacity: false, color: '#00838F' },
  { code: 'RU', nameFi: 'Venäjä', nameEn: 'Russia', link: 'NONE', flowId: 195, hasCapacity: false, color: '#757575' },
];

/** Period and polling interval of the border flows, in minutes (tier 1). */
export const FLOW_PERIOD_MIN = 3;
export const FLOW_POLL_MIN = 3;
/** Intraday capacities: 15-minute values polled hourly (tier 4). */
export const CAP_PERIOD_MIN = 15;
export const CAP_POLL_MIN = 60;

export const flowKey = (code: string) => `flow.${code}`;

export interface ProductionType {
  /** Key in the snapshot's `production` object. */
  key: string;
  /** Registry key for `/history`. */
  series: string;
  nameFi: string;
  nameEn: string;
  color: string;
  isForecast: boolean;
  isFossilFree: boolean;
  periodMin: number;
  pollMin: number;
}

/** Same order and colours as the Kotlin registry; the stacked chart draws them bottom first. */
export const productionTypes: ProductionType[] = [
  { key: 'nuclear', series: 'prod.nuclear', nameFi: 'Ydinvoima', nameEn: 'Nuclear', color: '#F9A825', isForecast: false, isFossilFree: true, periodMin: 3, pollMin: 6 },
  { key: 'wind', series: 'prod.wind', nameFi: 'Tuulivoima', nameEn: 'Wind', color: '#4FC3F7', isForecast: false, isFossilFree: true, periodMin: 3, pollMin: 6 },
  { key: 'hydro', series: 'prod.hydro', nameFi: 'Vesivoima', nameEn: 'Hydro', color: '#1E88E5', isForecast: false, isFossilFree: true, periodMin: 3, pollMin: 6 },
  { key: 'districtHeating', series: 'prod.districtHeating', nameFi: 'Kaukolämmön yhteistuotanto', nameEn: 'District heating CHP', color: '#8D6E63', isForecast: false, isFossilFree: false, periodMin: 3, pollMin: 6 },
  { key: 'industrial', series: 'prod.industrial', nameFi: 'Teollisuuden yhteistuotanto', nameEn: 'Industrial CHP', color: '#6D4C41', isForecast: false, isFossilFree: false, periodMin: 3, pollMin: 6 },
  { key: 'reserveAndSmall', series: 'prod.reserveAndSmall', nameFi: 'Varavoima ja pientuotanto', nameEn: 'Reserve plants and small-scale', color: '#9E9E9E', isForecast: false, isFossilFree: false, periodMin: 3, pollMin: 6 },
  { key: 'peakLoad', series: 'prod.peakLoad', nameFi: 'Huipputehoreservi', nameEn: 'Peak load power', color: '#E53935', isForecast: false, isFossilFree: false, periodMin: 3, pollMin: 6 },
  { key: 'solar', series: 'fc.solar', nameFi: 'Aurinkovoima (arvio)', nameEn: 'Solar (estimate)', color: '#FFD54F', isForecast: true, isFossilFree: true, periodMin: 15, pollMin: 15 },
];

/** Headline series on the Status view: tier 1 (3-minute) and the grid state (tier 2). */
export const CONSUMPTION_KEY = 'sys.consumption';
export const PRODUCTION_KEY = 'sys.production';
export const SYSTEM_PERIOD_MIN = 3;
export const SYSTEM_POLL_MIN = 3;
export const GRID_STATE_POLL_MIN = 6;
