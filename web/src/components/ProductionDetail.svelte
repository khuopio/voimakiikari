<script lang="ts">
  import { fetchHistory } from '../lib/api';
  import { i18n, localName, t } from '../lib/i18n.svelte';
  import { formatChange, formatMw, formatPercent } from '../lib/format';
  import { live } from '../lib/live.svelte';
  import type { History, HistoryRange } from '../lib/model';
  import { pollWhileVisible } from '../lib/poll';
  import type { ProductionRow } from '../lib/production';
  import { FORECAST_KEYS } from '../lib/registry';
  import { between, points } from '../lib/series';
  import RangeChips from './RangeChips.svelte';
  import TimeChart, { type ChartLine } from './TimeChart.svelte';

  /** One production type's chart, enlarged, opened by clicking its row on the Production page. */
  let { row, onclose }: { row: ProductionRow; onclose: () => void } = $props();

  const HOURS: Record<HistoryRange, number> = { '6h': 6, '24h': 24, '7d': 168 };
  /** How far ahead the wind forecast is drawn. */
  const AHEAD_HOURS = 24;

  let dialog: HTMLDialogElement;
  let range = $state<HistoryRange>('24h');
  let history = $state<History | null>(null);

  const isWind = $derived(row.type.key === 'wind');
  const keys = $derived(isWind ? [row.type.series, FORECAST_KEYS.wind] : [row.type.series]);

  $effect(() => {
    dialog.showModal();
    return () => dialog.close();
  });

  $effect(() => {
    const r = range;
    const k = keys;
    return pollWhileVisible(async () => {
      try {
        const h = await fetchHistory(k, r, 'production');
        if (r === range) history = h;
      } catch {
        // Keep what is shown.
      }
    }, 3 * 60_000);
  });

  const nowS = $derived(Math.floor(live.now.getTime() / 1000));
  const from = $derived(nowS - HOURS[range] * 3600);
  const to = $derived(isWind ? nowS + AHEAD_HOURS * 3600 : nowS);
  const own = $derived(between(points(history, row.type.series), from, nowS));
  const forecast = $derived(isWind ? between(points(history, FORECAST_KEYS.wind), from, to) : null);
  const ahead = $derived(forecast ? between(forecast, nowS) : null);
  const lines = $derived<ChartLine[]>([
    { key: row.type.key, label: isWind ? t('measured') : localName(row.type), color: row.type.color, t: own.t, v: own.v },
    ...(forecast
      ? [{ key: 'forecast', label: t('forecast'), color: row.type.color + '99', t: forecast.t, v: forecast.v, dashed: true }]
      : []),
  ]);
  const lang = $derived(i18n.lang);
  const details = $derived(
    [
      row.changeMw == null ? null : t('changePerPeriod', formatChange(row.changeMw, lang)),
      row.dayMinMw == null || row.dayMaxMw == null ? null : t('dayRange', formatMw(row.dayMinMw, lang), formatMw(row.dayMaxMw, lang)),
    ].filter(Boolean),
  );
  const windCap = $derived(live.snapshot?.windCapacityMw);
</script>

<dialog
  bind:this={dialog}
  class="detail"
  aria-labelledby="detail-title"
  oncancel={(e) => {
    e.preventDefault();
    onclose();
  }}
  onclick={(e) => {
    // A click on the backdrop lands on the dialog itself.
    if (e.target === dialog) onclose();
  }}
>
  <div class="body">
    <div class="top">
      <h2 id="detail-title"><span class="dot" style:background={row.type.color}></span>{localName(row.type)}</h2>
      <button class="close" onclick={onclose} aria-label={t('close')}>✕</button>
    </div>
    <div class="value-line">
      <span class={['value', { stale: row.stale }]}>{row.mw == null ? t('noData') : t('mw', formatMw(row.mw, lang))}</span>
      {#if row.sharePct != null}
        <span class="muted">{t('percent', formatPercent(row.sharePct, lang))}</span>
      {/if}
    </div>
    {#if details.length}
      <div class="muted small">{details.join(' · ')}</div>
    {/if}
    {#if ahead && ahead.v.length}
      <div class="small forecast-line">
        {t('windForecastRange', String(AHEAD_HOURS), formatMw(Math.min(...ahead.v), lang), formatMw(Math.max(...ahead.v), lang))}
      </div>
    {/if}
    <div class="chips"><RangeChips bind:range label={localName(row.type)} /></div>
    {#if own.t.length === 0 && !forecast?.t.length}
      <p class="muted">{history ? t('historyEmpty') : t('loading')}</p>
    {:else}
      <TimeChart {lines} {from} {to} nowLine={isWind ? nowS : undefined} yMin={0} minRange={50} height={380} legend={isWind} />
    {/if}
    {#if isWind}
      <p class="muted small">
        {(windCap ? t('windCapacity', formatMw(windCap, lang)) + '. ' : '') + t('forecastNote')}
      </p>
    {/if}
  </div>
</dialog>

<style>
  .detail {
    width: min(1100px, calc(100vw - 32px));
    max-height: calc(100vh - 32px);
    border: 1px solid var(--outline);
    border-radius: 12px;
    padding: 0;
    background: var(--surface);
    color: inherit;
  }
  .detail::backdrop { background: rgba(0, 0, 0, 0.5); }
  .body { padding: 16px 20px 20px; display: flex; flex-direction: column; gap: 8px; }
  .top { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
  h2 { display: flex; align-items: center; gap: 10px; font-size: 1.3rem; margin: 0; }
  .dot { width: 12px; height: 12px; border-radius: 50%; flex: none; }
  .close { background: none; border: none; font-size: 1.3rem; cursor: pointer; color: inherit; padding: 4px 8px; }
  .value-line { display: flex; align-items: baseline; gap: 10px; }
  .value { font-size: 1.8rem; font-weight: 700; font-variant-numeric: tabular-nums; }
  .stale { color: var(--faint); }
  .forecast-line { font-weight: 600; }
  .chips { margin: 6px 0; }
  p { margin: 4px 0 0; }
</style>
