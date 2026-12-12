/**
 * Finnish and English UI strings. Texts follow the Android app's strings.xml where the same
 * thing is shown, so both say the same.
 */

export type Lang = 'fi' | 'en';

const en = {
  appName: 'Voimakiikari',
  tagline: 'The Finnish power system now',
  tabTransfers: 'Transfers',
  tabStatus: 'Status',
  tabProduction: 'Production',
  tabSystem: 'System',
  tabMarket: 'Market',
  comingSoon: 'This view is coming in a later version of the web app.',
  sourceFingrid: 'Source: Fingrid (CC BY 4.0)',
  demoData: 'Demo data: not live values.',
  transfersTitle: 'Cross-border transfers',
  dataTime: 'Data from {0}',
  offlineShowing: 'Could not reach the server. Showing data fetched at {0}.',
  loading: 'Loading…',
  errorNoData: 'Could not load data from the server.',
  retry: 'Retry',
  staleHint: 'Grey values are out of date.',
  finland: 'Finland',
  mapLegend: 'Solid line: AC link. Dashed line: DC cable. Arrows point the way power flows.',
  exportTo: 'Export to {0}',
  importFrom: 'Import from {0}',
  exportShort: 'Export',
  importShort: 'Import',
  noFlow: 'No flow',
  noData: 'No data',
  mw: '{0} MW',
  capacityLine: 'Intraday capacity: export {0} MW, import {1} MW',
  linkAC: 'AC',
  linkDC: 'DC',
  linkNone: 'Not in use',
  updatedAt: 'Updated {0}',
  netExport: 'Net export',
  netImport: 'Net import',
  netBalanced: 'Balanced',
  shareOfConsumption: '{0} % of consumption',
  quietBorders: 'No flow in the last 24 h: {0}',
  historyTitle: 'Transfer history',
  range6h: '6 h',
  range24h: '24 h',
  range7d: '7 d',
  historyHint: 'Positive is export from Finland. Click a border to show it alone.',
  historyEmpty: 'No history yet.',
  feedDegraded: 'Some Fingrid series are delayed.',
  feedPaused: 'Fetching from Fingrid is paused for a moment.',
  language: 'Suomeksi',
};

export type Key = keyof typeof en;

const fi: Record<Key, string> = {
  appName: 'Voimakiikari',
  tagline: 'Suomen sähköjärjestelmä nyt',
  tabTransfers: 'Siirrot',
  tabStatus: 'Tila',
  tabProduction: 'Tuotanto',
  tabSystem: 'Järjestelmä',
  tabMarket: 'Markkina',
  comingSoon: 'Tämä näkymä tulee verkkosovelluksen myöhemmässä versiossa.',
  sourceFingrid: 'Lähde: Fingrid (CC BY 4.0)',
  demoData: 'Esimerkkidataa: ei todellisia arvoja.',
  transfersTitle: 'Rajasiirrot',
  dataTime: 'Tiedot ajalta {0}',
  offlineShowing: 'Palvelimeen ei saatu yhteyttä. Näytetään klo {0} haetut tiedot.',
  loading: 'Ladataan…',
  errorNoData: 'Tietoja ei voitu hakea palvelimelta.',
  retry: 'Yritä uudelleen',
  staleHint: 'Harmaat arvot ovat vanhentuneita.',
  finland: 'Suomi',
  mapLegend: 'Yhtenäinen viiva: vaihtosähköyhteys. Katkoviiva: tasasähkökaapeli. Nuoli näyttää siirron suunnan.',
  exportTo: 'Vienti: {0}',
  importFrom: 'Tuonti: {0}',
  exportShort: 'Vienti',
  importShort: 'Tuonti',
  noFlow: 'Ei siirtoa',
  noData: 'Ei tietoa',
  mw: '{0} MW',
  capacityLine: 'Päivänsisäinen kapasiteetti: vienti {0} MW, tuonti {1} MW',
  linkAC: 'AC',
  linkDC: 'DC',
  linkNone: 'Ei käytössä',
  updatedAt: 'Päivitetty {0}',
  netExport: 'Nettovienti',
  netImport: 'Nettotuonti',
  netBalanced: 'Tasapainossa',
  shareOfConsumption: '{0} % kulutuksesta',
  quietBorders: 'Ei siirtoa viimeisen 24 h aikana: {0}',
  historyTitle: 'Siirtohistoria',
  range6h: '6 h',
  range24h: '24 h',
  range7d: '7 vrk',
  historyHint: 'Positiivinen arvo on vientiä Suomesta. Napsauta rajaa näyttääksesi vain sen.',
  historyEmpty: 'Historiaa ei vielä ole.',
  feedDegraded: 'Osa Fingridin sarjoista on myöhässä.',
  feedPaused: 'Tietojen haku Fingridiltä on hetken tauolla.',
  language: 'In English',
};

const dictionaries: Record<Lang, Record<Key, string>> = { fi, en };
const STORAGE_KEY = 'voimakiikari.lang';

function initialLang(): Lang {
  const saved = typeof localStorage !== 'undefined' ? localStorage.getItem(STORAGE_KEY) : null;
  if (saved === 'fi' || saved === 'en') return saved;
  const nav = typeof navigator !== 'undefined' ? navigator.language : 'fi';
  return nav.toLowerCase().startsWith('en') ? 'en' : 'fi';
}

export const i18n = $state({ lang: initialLang() });

export function setLang(lang: Lang) {
  i18n.lang = lang;
  try {
    localStorage.setItem(STORAGE_KEY, lang);
  } catch {
    // Private mode: the choice lasts for this visit only.
  }
  document.documentElement.lang = lang;
}

export function t(key: Key, ...args: (string | number)[]): string {
  return dictionaries[i18n.lang][key].replace(/\{(\d)\}/g, (_, i) => String(args[Number(i)] ?? ''));
}

export function translate(lang: Lang, key: Key, ...args: (string | number)[]): string {
  return dictionaries[lang][key].replace(/\{(\d)\}/g, (_, i) => String(args[Number(i)] ?? ''));
}

export const borderName = (b: { nameFi: string; nameEn: string }) => (i18n.lang === 'fi' ? b.nameFi : b.nameEn);
