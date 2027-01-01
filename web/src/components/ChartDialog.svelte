<script lang="ts">
  import { untrack } from 'svelte';
  import { fetchFullWeek, fetchHistory } from '../lib/api';
  import { formatNumber } from '../lib/format';
  import { i18n, t } from '../lib/i18n.svelte';
  import { live } from '../lib/live.svelte';
  import type { History, HistoryRange } from '../lib/model';
  import { pollWhileVisible } from '../lib/poll';
  import { startsCoarse } from '../lib/series';
  import { chartSpan, RANGE_HOURS, type WallChart } from '../lib/wallCharts';
  import RangeChips from './RangeChips.svelte';
  import TimeChart from './TimeChart.svelte';

  /** A control room chart enlarged in a window, with 6 h, 24 h and 7 d views. */
  let {
    chart,
    initial,
    height,
    fontPx,
    outages,
    onclose,
  }: {
    chart: WallChart;
    /** The control room's own 24 h history, shown until the window has loaded its own. */
    initial: History | null;
    height: number;
    fontPx: number;
    /** A button to the outages behind this chart, when there are any. */
    outages?: { red: boolean; open: () => void };
    onclose: () => void;
  } = $props();

  let range = $state<HistoryRange>('24h');
  let loaded = $state.raw<{ range: HistoryRange; history: History } | null>(
    untrack(() => (initial ? { range: '24h', history: initial } : null)),
  );
  let failed = $state(false);

  $effect(() => {
    const r = range;
    const keys = chart.keys;
    let current = true;
    failed = false;
    const stop = pollWhileVisible(async () => {
      try {
        const history = await (r === '7d' ? fetchFullWeek(keys) : fetchHistory(keys, r));
        if (!current) return;
        loaded = { range: r, history };
        failed = false;
      } catch {
        if (current) failed = true;
      }
    }, 3 * 60_000);
    return () => {
      current = false;
      stop();
    };
  });

  // A longer history also covers a shorter view; a shorter one would leave most of the chart empty.
  const history = $derived(loaded && RANGE_HOURS[loaded.range] >= RANGE_HOURS[range] ? loaded.history : null);
  const nowS = $derived(Math.floor(live.now.getTime() / 1000));
  const span = $derived(chartSpan(chart, range, nowS, history));
  const lines = $derived(chart.lines(history, span));
  const notes = $derived(
    [
      chart.style.band ? t('chartOutside', chart.style.band.map((v) => formatNumber(v, i18n.lang, 1)).join('–')) : null,
      range === '7d' && lines.some((l) => startsCoarse(l.t)) ? t('chartOldAverages') : null,
    ].filter(Boolean),
  );

  let dialog: HTMLDialogElement;
  $effect(() => {
    dialog.showModal();
    return () => dialog.close();
  });
</script>

<dialog
  bind:this={dialog}
  aria-labelledby="chart-dialog-title"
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
      <h2 id="chart-dialog-title">{chart.title}</h2>
      <RangeChips bind:range label={chart.title} />
      {#if outages}
        <button class={['outages', { red: outages.red }]} aria-haspopup="dialog" onclick={outages.open}>{t('outagesDialogTitle')} <span aria-hidden="true">›</span></button>
      {/if}
      <button class="close" onclick={onclose} aria-label={t('close')}>✕</button>
    </div>
    <div class="plot" style:min-height="{height}px">
      {#if history}
        <TimeChart {...chart.style} markOutside {lines} from={span.from} to={span.to} nowLine={span.to > nowS ? nowS : undefined} toggle={lines.length > 2} {height} {fontPx} />
      {:else}
        <p class="muted" role="status">{failed ? t('controlNoData') : t('loading')}</p>
      {/if}
    </div>
    <p class="muted small">{notes.join(' ')}</p>
  </div>
</dialog>

<style>
  dialog {
    width: min(90rem, calc(100vw - 2rem));
    max-width: none;
    max-height: calc(100vh - 2rem);
    border: 1px solid var(--outline);
    border-radius: 0.75rem;
    padding: 0;
    background: var(--surface);
    color: var(--on-surface);
  }
  dialog::backdrop { background: rgba(0, 0, 0, 0.5); }
  .body { padding: 0.8rem 1.25rem 1rem; }
  .top { display: flex; flex-wrap: wrap; align-items: center; gap: 0.5rem 1.5rem; margin-bottom: 0.8rem; }
  h2 { font-size: 1.3rem; margin: 0; }
  .close { margin-left: auto; background: none; border: none; font-size: 1.3rem; cursor: pointer; padding: 0.25rem 0.5rem; }
  .outages { background: none; border: none; padding: 0; font-weight: 600; color: var(--warn); cursor: pointer; }
  .outages.red { color: var(--import); }
  .outages:hover { text-decoration: underline; }
  p { margin: 0; }
  /* Kept when empty, so the window does not change size between ranges. */
  .small { margin-top: 0.6rem; min-height: 1.3em; }
</style>
