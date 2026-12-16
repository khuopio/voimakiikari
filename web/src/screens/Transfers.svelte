<script lang="ts">
  import { fetchHistory, fetchSnapshot, TRANSFER_KEYS } from '../lib/api';
  import { i18n, t, borderName, type Key } from '../lib/i18n.svelte';
  import { formatMw, formatPercent, formatTime } from '../lib/format';
  import { HISTORY_RANGES, type History, type HistoryRange, type Snapshot } from '../lib/model';
  import { borderStates, netPosition, parseTime, quietBorders } from '../lib/transfers';
  import { pollWhileVisible } from '../lib/poll';
  import TransferMap from '../components/TransferMap.svelte';
  import BorderCard from '../components/BorderCard.svelte';
  import HistoryChart from '../components/HistoryChart.svelte';
  import FeedNote from '../components/FeedNote.svelte';

  const SNAPSHOT_MS = 60_000;
  const HISTORY_MS = 3 * 60_000;

  let snapshot = $state<Snapshot | null>(null);
  let fetchedAt = $state<Date | null>(null);
  let snapshotError = $state(false);
  let history = $state<History | null>(null);
  let history24h = $state<History | null>(null);
  let range = $state<HistoryRange>('24h');
  let now = $state(new Date());

  async function loadSnapshot() {
    try {
      snapshot = await fetchSnapshot();
      fetchedAt = new Date();
      snapshotError = false;
    } catch {
      snapshotError = true;
    }
    now = new Date();
  }

  async function loadHistory(r: HistoryRange) {
    try {
      const h = await fetchHistory(TRANSFER_KEYS, r);
      if (r !== range) return;
      history = h;
      if (r === '24h') history24h = h;
      else if (!history24h) history24h = await fetchHistory(TRANSFER_KEYS, '24h');
    } catch {
      // The chart keeps what it has; the snapshot error note covers a dead server.
    }
  }

  $effect(() => pollWhileVisible(loadSnapshot, SNAPSHOT_MS));
  $effect(() => {
    const r = range;
    return pollWhileVisible(() => loadHistory(r), HISTORY_MS);
  });

  const states = $derived(borderStates(snapshot, now));
  const quiet = $derived(quietBorders(states, history24h));
  const cards = $derived(states.filter((s) => !quiet.has(s.border.code)));
  const net = $derived(netPosition(states, snapshot?.consumptionMw));
  const dataTime = $derived(parseTime(snapshot?.time));
  const anyStale = $derived(states.some((s) => s.stale));
  const rangeLabel: Record<HistoryRange, Key> = { '6h': 'range6h', '24h': 'range24h', '7d': 'range7d' };
</script>

<div class="head">
  <h2>{t('transfersTitle')}</h2>
  {#if dataTime}
    <span class="muted small">{t('dataTime', formatTime(dataTime, i18n.lang, now))}</span>
  {/if}
</div>

{#if snapshotError}
  <div class="card error">
    {#if fetchedAt}
      {t('offlineShowing', formatTime(fetchedAt, i18n.lang, now))}
    {:else}
      {t('errorNoData')}
    {/if}
    <button onclick={loadSnapshot}>{t('retry')}</button>
  </div>
{:else if !snapshot}
  <p class="muted">{t('loading')}</p>
{/if}

<FeedNote status={snapshot?.serverStatus} />

<div class="grid">
  <section class="map card">
    <TransferMap {states} />
    <p class="muted small">{t('mapLegend')}</p>
  </section>

  <section class="side">
    {#if net}
      <div class="card net" class:stale={net.stale}>
        <div class="muted small">
          {net.mw >= 0.5 ? t('netExport') : net.mw <= -0.5 ? t('netImport') : t('netBalanced')}
        </div>
        <div class="big">{t('mw', formatMw(Math.abs(net.mw), i18n.lang))}</div>
        {#if net.shareOfConsumption != null}
          <div class="muted small">{t('shareOfConsumption', formatPercent(net.shareOfConsumption, i18n.lang))}</div>
        {/if}
      </div>
    {/if}
    {#each cards as state (state.border.code)}
      <BorderCard {state} {now} />
    {/each}
    {#if quiet.size > 0}
      <div class="card quiet muted small">
        {t('quietBorders', states.filter((s) => quiet.has(s.border.code)).map((s) => borderName(s.border)).join(', '))}
      </div>
    {/if}
    {#if anyStale}
      <p class="muted small">{t('staleHint')}</p>
    {/if}
  </section>
</div>

<section class="card history">
  <div class="head">
    <h3>{t('historyTitle')}</h3>
    <div class="ranges" role="group" aria-label={t('historyTitle')}>
      {#each HISTORY_RANGES as r (r)}
        <button class:active={range === r} aria-pressed={range === r} onclick={() => (range = r)}>{t(rangeLabel[r])}</button>
      {/each}
    </div>
  </div>
  <HistoryChart {history} />
  <p class="muted small">{t('historyHint')}</p>
</section>

<style>
  .head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 12px; }
  h2 { font-size: 1.15rem; }
  h3 { font-size: 1rem; }
  .grid { display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(0, 1fr); gap: 16px; margin-bottom: 16px; }
  .side { display: flex; flex-direction: column; gap: 10px; }
  .map p { margin: 8px 0 0; }
  .net .big { font-size: 1.6rem; font-weight: 700; }
  .net.stale .big { color: var(--faint); }
  .error { margin-bottom: 12px; display: flex; gap: 12px; align-items: center; justify-content: space-between; }
  .error button, .ranges button {
    background: none;
    border: 1px solid var(--outline);
    border-radius: 999px;
    padding: 4px 12px;
    cursor: pointer;
  }
  .ranges { display: flex; gap: 6px; }
  .ranges button.active { background: var(--primary); color: var(--on-primary); border-color: var(--primary); }
  .history p { margin: 8px 0 0; }
  @media (max-width: 800px) {
    .grid { grid-template-columns: 1fr; }
  }
</style>
