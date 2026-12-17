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
  /** Has Fingrid intraday capacities: what is still free for intraday trade, not the link's size. */
  hasCapacity: boolean;
  color: string;
  /** Most the link carries for the market, MW, both directions (Kotlin registry `linkMw`). */
  linkMw?: number;
}

export const borders: Border[] = [
  { code: 'SE1', nameFi: 'Pohjois-Ruotsi', nameEn: 'Northern Sweden', link: 'AC', flowId: 87, hasCapacity: true, color: '#2E7D32', linkMw: 2000 },
  { code: 'SE3', nameFi: 'Keski-Ruotsi', nameEn: 'Central Sweden', link: 'DC', flowId: 89, hasCapacity: true, color: '#1565C0', linkMw: 1200 },
  { code: 'EE', nameFi: 'Viro', nameEn: 'Estonia', link: 'DC', flowId: 180, hasCapacity: true, color: '#6A1B9A', linkMw: 1016 },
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

/** Periods and polling intervals (minutes) of the System and Market series, from the Kotlin registry. */
export const SERIES = {
  frequency: { key: 'sys.frequency', field: 'frequencyHz', periodMin: 3, pollMin: 6 },
  kinetic: { key: 'sys.kineticEnergy', field: 'kineticEnergyGws', periodMin: 15, pollMin: 15 },
  co2Consumed: { key: 'sys.co2Consumed', field: 'co2Consumed', periodMin: 3, pollMin: 6 },
  co2Produced: { key: 'sys.co2Produced', field: 'co2Produced', periodMin: 3, pollMin: 6 },
  boilers: { key: 'sys.boilers', field: 'boilersMw', periodMin: 1, pollMin: 6 },
  charging: { key: 'sys.battery', field: 'batteryMw', periodMin: 3, pollMin: 6 },
  discharging: { key: 'sys.batteryDischarge', field: 'batteryDischargeMw', periodMin: 3, pollMin: 6 },
  consumption: { key: 'sys.consumption', field: 'consumptionMw', periodMin: 3, pollMin: 3 },
  regulationUp: { key: 'reg.upSA', field: 'regulationUpMw', periodMin: 15, pollMin: 60 },
  tempOulu: { key: 'temp.oulu', field: 'temperatureOulu', periodMin: 3, pollMin: 60 },
  tempRovaniemi: { key: 'temp.rovaniemi', field: 'temperatureRovaniemi', periodMin: 3, pollMin: 60 },
} as const;

export const FORECAST_KEYS = { consumption: 'fc.consumption', wind: 'fc.wind' } as const;
/** Activated mFRR regulation: scheduled (SA) and direct (DA) activation, downward published as negative. */
export const REGULATION_KEYS = { upSA: 'reg.upSA', upDA: 'reg.upDA', downSA: 'reg.downSA', downDA: 'reg.downDA' } as const;
export const PRICE_KEYS = { dayAhead: 'price.dayAhead', fcrnDown: 'price.imbalance420', fcrnUp: 'price.imbalance421' } as const;
/** Borders with intraday capacity series, and their registry keys. */
export const CAPACITY_BORDERS = ['SE1', 'SE3', 'EE'];
export const capKey = (code: string, dir: 'export' | 'import') => `cap.${code}.${dir}`;
/** Finnish VAT on electricity since 1 September 2024. */
export const VAT = 0.255;
