<script lang="ts">
  import { fetchHistory } from '../lib/api';
  import { i18n, localName, t } from '../lib/i18n.svelte';
  import { formatChange, formatMw, formatPercent, formatTime } from '../lib/format';
  import { live } from '../lib/live.svelte';
  import type { History, HistoryRange } from '../lib/model';
  import { pollWhileVisible } from '../lib/poll';
  import { FORECAST_KEYS, productionTypes } from '../lib/registry';
  import { forecastRange, productionSummary, reactorRows, reactors, stack, type ProductionRow } from '../lib/production';
  import { between, points } from '../lib/series';
  import DataHeader from '../components/DataHeader.svelte';
  import RangeChips from '../components/RangeChips.svelte';
  import Sparkline from '../components/Sparkline.svelte';
  import TimeChart, { type ChartLine } from '../components/TimeChart.svelte';
  import OutagesCard from '../components/OutagesCard.svelte';
  import ProductionDetail from '../components/ProductionDetail.svelte';
  import { reactorOutages } from '../lib/outages';

  const KEYS = productionTypes.map((p) => p.series);
  /** The rows also show the wind forecast for the next 24 h. */
  const ROW_KEYS = [...KEYS, FORECAST_KEYS.wind];
  const FORECAST_HOURS = 24;
  const REACTOR_KEYS = reactors.map((r) => r.series);
  const HOURS: Record<HistoryRange, number> = { '6h': 6, '24h': 24, '7d': 168 };

  let history24h = $state<History | null>(null);
  let history = $state<History | null>(null);
  let range = $state<HistoryRange>('24h');

  async function load(r: HistoryRange) {
    try {
      const h = await fetchHistory(r === '24h' ? ROW_KEYS : KEYS, r, 'production');
      if (r !== range) return;
      history = h;
      // Rows (change, sparkline, today's low and high, wind forecast) always use the last 24 h.
      history24h = r === '24h' ? h : await fetchHistory(ROW_KEYS, '24h');
    } catch {
      // Keep what is shown.
    }
  }
  $effect(() => {
    const r = range;
    return pollWhileVisible(() => load(r), 3 * 60_000);
  });

  // The reactor chart has its own range.
  let reactorRange = $state<HistoryRange>('24h');
  let reactorHistory = $state<History | null>(null);
  async function loadReactors(r: HistoryRange) {
    try {
      const h = await fetchHistory(REACTOR_KEYS, r, 'production');
      if (r === reactorRange) reactorHistory = h;
    } catch {
      // Keep what is shown.
    }
  }
  $effect(() => {
    const r = reactorRange;
    return pollWhileVisible(() => loadReactors(r), 3 * 60_000);
  });

  const summary = $derived(productionSummary(live.snapshot, history24h, live.now));
  const nowS = $derived(Math.floor(live.now.getTime() / 1000));
  const from = $derived(nowS - HOURS[range] * 3600);
  const stacked = $derived(stack(history, from, nowS));
  const mixLines = $derived(
    productionTypes.map((p, i): ChartLine => ({
      key: p.key,
      label: localName(p),
      color: p.color,
      t: stacked.t,
      v: stacked.tops[i],
      shown: stacked.own[i],
    })),
  );
  const windAhead = $derived(forecastRange(history24h, FORECAST_KEYS.wind, nowS, FORECAST_HOURS));
  /** The type whose enlarged chart is open. */
  let openKey = $state<string | null>(null);
  const openRow = $derived<ProductionRow | undefined>(summary.rows.find((r) => r.type.key === openKey));
  const byKey = $derived(new Map(summary.rows.map((r) => [r.type.key, r])));
  const reactorList = $derived(reactorRows(live.snapshot, reactorHistory, live.now));
  const reactorFrom = $derived(nowS - HOURS[reactorRange] * 3600);
  const reactorLines = $derived(
    reactorList.map((r): ChartLine => {
      const p = between(points(reactorHistory, r.reactor.series), reactorFrom, nowS);
      return { key: r.reactor.code, label: localName(r.reactor), color: r.reactor.color, t: p.t, v: p.v };
    }),
  );
  const anyStale = $derived(summary.rows.some((r) => r.stale) || reactorList.some((r) => r.stale));
  const reactorOut = $derived(reactorOutages(live.snapshot));
  const outageText = (code: string) => {
    const o = reactorOut.get(code);
    if (!o?.end) return null;
    const until = formatTime(new Date(o.end), i18n.lang, live.now);
    const partial = o.unavailableMw != null && o.installedMw != null && o.unavailableMw < o.installedMw - 0.5;
    return partial ? t('reactorOutagePartial', formatMw(o.unavailableMw ?? 0, i18n.lang), until) : t('reactorOutage', until);
  };
</script>

<DataHeader title={t('productionTitle')} />

<section class="card summary">
  <div>
    <div class="muted small">{t('sumOfTypes')}</div>
    <div class="big">{summary.totalMw == null ? '–' : t('mw', formatMw(summary.totalMw, i18n.lang))}</div>
  </div>
  <div title={t('fossilFreeTip')}>
    <div class="muted small">{t('fossilFree')}</div>
    <div class="big">{summary.fossilFreePct == null ? '–' : t('percent', formatPercent(summary.fossilFreePct, i18n.lang))}</div>
  </div>
  {#if summary.windOfCapacityPct != null}
    <div>
      <div class="muted small">{t('windOfCapacity')}</div>
      <div class="big">{t('percent', formatPercent(summary.windOfCapacityPct, i18n.lang))}</div>
    </div>
  {/if}
</section>

<div class="grid">
  <section class="rows">
    {#each summary.rows as r (r.type.key)}
      <button class="card row" onclick={() => (openKey = r.type.key)} title={t('openChart')}>
        <div class="info">
          <div class="name"><span class="dot" style:background={r.type.color}></span>{localName(r.type)}</div>
          <div class="value-line">
            <span class={['value', { stale: r.stale }]}>{r.mw == null ? t('noData') : t('mw', formatMw(r.mw, i18n.lang))}</span>
            {#if r.sharePct != null}
              <span class="muted">{t('percent', formatPercent(r.sharePct, i18n.lang))}</span>
            {/if}
          </div>
          <div class="muted small">
            {[
              r.changeMw == null ? null : t('changePerPeriod', formatChange(r.changeMw, i18n.lang)),
              r.dayMinMw == null || r.dayMaxMw == null ? null : t('dayRange', formatMw(r.dayMinMw, i18n.lang), formatMw(r.dayMaxMw, i18n.lang)),
            ]
              .filter(Boolean)
              .join(' · ')}
          </div>
          {#if r.type.key === 'wind' && windAhead}
            <div class="muted small">
              {t('windForecastRange', String(FORECAST_HOURS), formatMw(windAhead.min, i18n.lang), formatMw(windAhead.max, i18n.lang))}
            </div>
          {/if}
        </div>
        <Sparkline points={r.sparkline} color={r.type.color} />
      </button>
    {/each}

  </section>

  <section class="card mix">
    <div class="head">
      <h3>{t('productionMixTitle')}</h3>
      <RangeChips bind:range label={t('productionMixTitle')} />
    </div>
    <TimeChart lines={mixLines} {from} to={nowS} stacked legend={false} />
    <div class="mix-legend">
      {#each [...productionTypes].reverse() as p (p.key)}
        {const r = $derived(byKey.get(p.key))}
        <div class="mix-row">
          <span class="dot" style:background={p.color}></span>
          <span class="label">{localName(p)}</span>
          <span class={{ stale: r?.stale }}>{r?.mw == null ? '–' : t('mw', formatMw(r.mw, i18n.lang))}</span>
        </div>
      {/each}
    </div>
  </section>
</div>

{#if reactorList.length > 0}
  <section class="card reactors">
    <div class="head">
      <h3>{t('reactorsTitle')}</h3>
      <RangeChips bind:range={reactorRange} label={t('reactorsTitle')} />
    </div>
    <TimeChart lines={reactorLines} from={reactorFrom} to={nowS} yMin={0} toggle height={280} />
    <div class="reactor-list">
      {#each reactorList as r (r.reactor.code)}
        <div class="reactor-cell">
          <div class="reactor">
            <span class="dot" style:background={r.reactor.color}></span>
            <span class="label">{localName(r.reactor)}</span>
            <span class="muted small">{r.time ? t('asOf', formatTime(r.time, i18n.lang, live.now)) : ''}</span>
            <span class={['reactor-mw', { stale: r.stale }]}>{r.mw == null ? '–' : t('mw', formatMw(r.mw, i18n.lang))}</span>
          </div>
          {#if outageText(r.reactor.code)}
            {const o = $derived(reactorOut.get(r.reactor.code))}
            <div class={['small reactor-outage', { red: o?.planned === false }]}>{outageText(r.reactor.code)}</div>
          {/if}
        </div>
      {/each}
    </div>
    <p class="muted small">
      {t('reactorsNote')}
      {#if reactorList.some((r) => r.reactor.code.startsWith('LO'))}{t('reactorsNoteLoviisa')}{/if}
    </p>
  </section>
{/if}

<OutagesCard />

{#if openRow}
  <ProductionDetail row={openRow} onclose={() => (openKey = null)} />
{/if}

<p class="muted small note">{t('solarEstimateNote')}</p>
{#if anyStale}
  <p class="muted small">{t('staleHint')}</p>
{/if}

<style>
  .summary { display: flex; gap: 16px; flex-wrap: wrap; margin-bottom: 16px; }
  .summary > div { flex: 1 1 140px; }
  .big { font-size: 1.6rem; font-weight: 700; font-variant-numeric: tabular-nums; }
  .grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1.3fr); gap: 16px; align-items: start; }
  .rows { display: flex; flex-direction: column; gap: 8px; }
  .row {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 10px 14px;
    width: 100%;
    text-align: left;
    font: inherit;
    color: inherit;
    cursor: pointer;
  }
  .row:hover { border-color: var(--primary); }
  .row:focus-visible { outline: 2px solid var(--primary); outline-offset: 2px; }
  .info { flex: 1; min-width: 0; }
  .name { display: flex; align-items: center; gap: 8px; font-weight: 600; }
  .value-line { display: flex; align-items: baseline; gap: 8px; }
  .value { font-size: 1.25rem; font-weight: 700; font-variant-numeric: tabular-nums; }
  .stale { color: var(--faint); }
  .dot { width: 10px; height: 10px; border-radius: 50%; flex: none; }
  .head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 12px; }
  h3 { font-size: 1rem; }
  .mix { position: sticky; top: 12px; }
  .mix-legend { margin-top: 10px; display: flex; flex-direction: column; gap: 4px; font-size: 0.85rem; }
  .mix-row { display: flex; align-items: center; gap: 8px; font-variant-numeric: tabular-nums; }
  .label { flex: 1; }
  .note { margin-top: 16px; }
  .reactors { margin-top: 16px; }
  .reactors p { margin: 8px 0 0; }
  .reactor-list { margin-top: 10px; display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 4px 24px; }
  .reactor > * { white-space: nowrap; }
  .reactor { display: flex; align-items: center; gap: 10px; font-variant-numeric: tabular-nums; }
  .reactor-cell { min-width: 0; }
  .reactor-outage { color: var(--warn); font-weight: 600; padding-left: 20px; }
  .reactor-outage.red { color: var(--import); }
  .reactor-mw { font-weight: 700; min-width: 5.5em; text-align: right; }
  @media (max-width: 800px) {
    .grid { grid-template-columns: minmax(0, 1fr); }
    .mix { position: static; }
  }
</style>
