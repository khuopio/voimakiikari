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
