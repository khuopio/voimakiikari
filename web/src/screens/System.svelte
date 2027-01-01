<script lang="ts">
  import { fetchEvents, fetchHistory } from '../lib/api';
  import { i18n, t } from '../lib/i18n.svelte';
  import { formatMw, formatNumber } from '../lib/format';
  import { live } from '../lib/live.svelte';
  import type { FrequencyEvent, History, HistoryRange } from '../lib/model';
  import { pollWhileVisible } from '../lib/poll';
  import { FORECAST_KEYS, REGULATION_KEYS, SERIES } from '../lib/registry';
  import { between, points } from '../lib/series';
  import { INERTIA_LOW_GWS, INERTIA_VERY_LOW_GWS, NORMAL_FREQUENCY, inertiaLevel, reading, regulation } from '../lib/system';
  import { parseTime } from '../lib/transfers';
  import EventsCard from '../components/EventsCard.svelte';
  import DataHeader from '../components/DataHeader.svelte';
  import Panel from '../components/Panel.svelte';
  import RangeChips from '../components/RangeChips.svelte';
  import TimeChart, { type ChartLine } from '../components/TimeChart.svelte';

  const KEYS = [
    ...Object.values(SERIES).map((s) => s.key),
    ...Object.values(REGULATION_KEYS),
    ...Object.values(FORECAST_KEYS),
    'prod.wind',
  ];
  const COLORS = {
    frequency: '#00838F',
    kinetic: '#5E35B1',
    up: '#2E7D32',
    down: '#C62828',
    consumed: '#6D4C41',
    produced: '#8D6E63',
    consumption: '#E65100',
    wind: '#0288D1',
    boilers: '#D84315',
    charging: '#3949AB',
    discharging: '#00897B',
    oulu: '#1E88E5',
    rovaniemi: '#7E57C2',
  };

  const HOURS: Record<HistoryRange, number> = { '6h': 6, '24h': 24, '7d': 168 };

  // One range for every chart on the page. The frequency chart is the exception at 24 h: it
  // keeps its 6 h close-up there, as before, and follows the 7 d choice.
  let range = $state<HistoryRange>('24h');
  let history = $state<History | null>(null);
  async function load(r: HistoryRange) {
    try {
      const h = await fetchHistory(KEYS, r, 'system');
      if (r === range) history = h;
    } catch {
      // Keep what is shown.
    }
  }
  $effect(() => {
    const r = range;
    return pollWhileVisible(() => load(r), 3 * 60_000);
  });

  let events = $state.raw<FrequencyEvent[] | null>(null);
  let eventsFailed = $state(false);
  async function loadEvents() {
    try {
      events = (await fetchEvents()).events;
      eventsFailed = false;
    } catch {
      eventsFailed = true;
    }
  }
  $effect(() => pollWhileVisible(loadEvents, 3 * 60_000));

  const now = $derived(live.now);
  const nowS = $derived(Math.floor(now.getTime() / 1000));
  const r = (spec: (typeof SERIES)[keyof typeof SERIES]) => reading(live.snapshot, spec, now);

  const freq = $derived(r(SERIES.frequency));
  const kinetic = $derived(r(SERIES.kinetic));
  const co2c = $derived(r(SERIES.co2Consumed));
  const co2p = $derived(r(SERIES.co2Produced));
  const boilers = $derived(r(SERIES.boilers));
  const charging = $derived(r(SERIES.charging));
  const discharging = $derived(r(SERIES.discharging));
  const consumption = $derived(r(SERIES.consumption));
  const oulu = $derived(r(SERIES.tempOulu));
  const rovaniemi = $derived(r(SERIES.tempRovaniemi));
  const regUp = $derived(r(SERIES.regulationUp));
  const regDown = $derived(reading(live.snapshot, { ...SERIES.regulationUp, field: 'regulationDownMw' }, now));
  const reg = $derived(regulation(history));
  const wind = $derived(live.snapshot?.production?.wind);

  const lang = $derived(i18n.lang);
  const num = (v: number | null, decimals: number, unit: string) => (v == null ? t('noData') : `${formatNumber(v, lang, decimals)} ${unit}`);
  const mw = (v: number | null) => (v == null ? t('noData') : t('mw', formatMw(v, lang)));

  /** A chart line from a history series, between [from] and [to] epoch seconds. */
  const line = (key: string, label: string, color: string, from: number, to = nowS, dashed = false): ChartLine => {
    const p = between(points(history, key), from, to);
    return { key, label, color, t: p.t, v: p.v, dashed };
  };
  const day = $derived(nowS - HOURS[range] * 3600);
  const sixHours = $derived(nowS - (range === '7d' ? 168 : 6) * 3600);
  const ahead = $derived(nowS + 12 * 3600);
  const quarter = $derived(parseTime(live.snapshot?.timestamps?.regulationUpMw));
  const clock = (d: Date) =>
    d.toLocaleTimeString(lang === 'fi' ? 'fi-FI' : 'en-GB', { timeZone: 'Europe/Helsinki', hour: '2-digit', minute: '2-digit' });
  const freqOutside = $derived(freq.value != null && (freq.value < NORMAL_FREQUENCY[0] || freq.value > NORMAL_FREQUENCY[1]));
  const inertia = $derived(inertiaLevel(kinetic.value));
  const inertiaTag = $derived(inertia === 'veryLow' ? t('inertiaVeryLow') : inertia === 'low' ? t('inertiaLow') : undefined);
  const inertiaThresholds = [
    { value: INERTIA_LOW_GWS, color: '--warn' },
    { value: INERTIA_VERY_LOW_GWS, color: '--import' },
  ];
  const anyStale = $derived([freq, kinetic, co2c, boilers, charging, consumption].some((x) => x.stale));
</script>

<DataHeader title={t('systemTitle')} />

<div class="range">
  <RangeChips bind:range label={t('systemRange')} />
</div>

<div class="grid">
  <Panel
    title={t('frequency')}
    {now}
    time={freq.time}
    values={[{ text: num(freq.value, 3, 'Hz'), stale: freq.stale, alert: freqOutside }]}
    note={t('frequencyNote')}
  >
    <TimeChart
      lines={[line(SERIES.frequency.key, t('frequency'), COLORS.frequency, sixHours)]}
      from={sixHours}
      to={nowS}
      unit="Hz"
      format={(v, l) => formatNumber(v, l as 'fi', 2)}
      band={NORMAL_FREQUENCY}
      minRange={0.2}
      legend={false}
      height={200}
    />
  </Panel>

  <Panel
    title={t('kineticEnergy')}
    {now}
    time={kinetic.time}
    values={[
      {
        text: num(kinetic.value, 0, 'GWs'),
        stale: kinetic.stale,
        warn: inertia === 'low',
        alert: inertia === 'veryLow',
        tag: inertiaTag,
      },
    ]}
    note={t('kineticEnergyNote') + ' ' + t('inertiaLevelsNote')}
  >
    <TimeChart
      lines={[line(SERIES.kinetic.key, t('kineticEnergy'), COLORS.kinetic, day)]}
      from={day}
      to={nowS}
      unit="GWs"
      minRange={20}
      thresholds={inertiaThresholds}
      legend={false}
      height={200}
    />
  </Panel>

  <Panel
    title={t('regulationTitle')}
    {now}
    values={[
      { label: t('regulationUp'), color: COLORS.up, text: mw(regUp.value), stale: regUp.stale },
      { label: t('regulationDown'), color: COLORS.down, text: mw(regDown.value), stale: regDown.stale },
    ]}
    note={t('regulationNote')}
  >
    {#if quarter}
      <div class="muted small quarter">{t('regulationQuarter', clock(quarter), clock(new Date(quarter.getTime() + 15 * 60_000)))}</div>
    {/if}
    <TimeChart
      lines={[
        { key: 'up', label: t('regulationUp'), color: COLORS.up, ...between(reg.up, day) },
        { key: 'down', label: t('regulationDown'), color: COLORS.down, ...between(reg.down, day) },
      ]}
      from={day}
      to={nowS}
      yMin={0}
      minRange={50}
      stepped
      height={200}
    />
  </Panel>

  <Panel
    title={t('emissionsTitle')}
    {now}
    time={co2c.time}
    values={[
      { label: t('co2Consumed'), color: COLORS.consumed, text: num(co2c.value, 0, t('co2Unit')), stale: co2c.stale },
      { label: t('co2Produced'), color: COLORS.produced, text: num(co2p.value, 0, t('co2Unit')), stale: co2p.stale },
    ]}
    note={t('emissionsNote')}
  >
    <TimeChart
      lines={[
        line(SERIES.co2Consumed.key, t('co2Consumed'), COLORS.consumed, day),
        line(SERIES.co2Produced.key, t('co2Produced'), COLORS.produced, day),
      ]}
      from={day}
      to={nowS}
      unit={t('co2Unit')}
      minRange={10}
      height={200}
    />
  </Panel>

  <Panel
    title={t('consumptionForecast')}
    {now}
    time={consumption.time}
    values={[{ text: mw(consumption.value), stale: consumption.stale }]}
    note={t('forecastNote')}
  >
    <TimeChart
      lines={[
        line(SERIES.consumption.key, t('measured'), COLORS.consumption, day),
        line(FORECAST_KEYS.consumption, t('forecast'), COLORS.consumption + '99', day, ahead, true),
      ]}
      from={day}
      to={ahead}
      nowLine={nowS}
      height={200}
    />
  </Panel>

  <Panel
    title={t('windForecast')}
    {now}
    time={parseTime(wind?.t)}
    values={[{ text: mw(wind?.mw ?? null) }]}
    note={(live.snapshot?.windCapacityMw ? t('windCapacity', formatMw(live.snapshot.windCapacityMw, lang)) + '. ' : '') + t('forecastNote')}
  >
    <TimeChart
      lines={[
        line('prod.wind', t('measured'), COLORS.wind, day),
        line(FORECAST_KEYS.wind, t('forecast'), COLORS.wind + '99', day, ahead, true),
      ]}
      from={day}
      to={ahead}
      nowLine={nowS}
      yMin={0}
      height={200}
    />
  </Panel>

  <Panel
    title={t('electricBoilers')}
    {now}
    time={boilers.time}
    values={[{ text: mw(boilers.value), stale: boilers.stale }]}
    note={t('boilersNote')}
  >
    <TimeChart
      lines={[line(SERIES.boilers.key, t('electricBoilers'), COLORS.boilers, day)]}
      from={day}
      to={nowS}
      yMin={0}
      legend={false}
      height={200}
    />
  </Panel>

  <Panel
    title={t('batteries')}
    {now}
    time={charging.time}
    values={[
      { label: t('batteryCharging'), color: COLORS.charging, text: mw(charging.value), stale: charging.stale },
      { label: t('batteryDischarging'), color: COLORS.discharging, text: mw(discharging.value), stale: discharging.stale },
    ]}
    note={(live.snapshot?.batteryCapacityMw ? t('batteryCapacity', formatMw(live.snapshot.batteryCapacityMw, lang)) + '. ' : '') + t('batteriesNote')}
  >
    <TimeChart
      lines={[
        line(SERIES.charging.key, t('batteryCharging'), COLORS.charging, day),
        line(SERIES.discharging.key, t('batteryDischarging'), COLORS.discharging, day),
      ]}
      from={day}
      to={nowS}
      yMin={0}
      toggle
      height={200}
    />
  </Panel>

  <Panel
    title={t('temperatures')}
    {now}
    time={oulu.time}
    values={[
      { label: t('oulu'), color: COLORS.oulu, text: num(oulu.value, 1, '°C'), stale: oulu.stale },
      { label: t('rovaniemi'), color: COLORS.rovaniemi, text: num(rovaniemi.value, 1, '°C'), stale: rovaniemi.stale },
    ]}
  >
    <TimeChart
      lines={[
        line(SERIES.tempOulu.key, t('oulu'), COLORS.oulu, day),
        line(SERIES.tempRovaniemi.key, t('rovaniemi'), COLORS.rovaniemi, day),
      ]}
      from={day}
      to={nowS}
      unit="°C"
      format={(v, l) => formatNumber(v, l as 'fi', 0)}
      minRange={4}
      height={200}
    />
  </Panel>
</div>

<EventsCard {events} failed={eventsFailed} limit={5} />

{#if anyStale}
  <p class="muted small">{t('staleHint')}</p>
{/if}

<style>
  .grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
  .quarter { margin-bottom: 6px; }
  .range { display: flex; justify-content: flex-end; margin-bottom: 12px; }
  @media (max-width: 800px) {
    .grid { grid-template-columns: minmax(0, 1fr); }
  }
</style>
