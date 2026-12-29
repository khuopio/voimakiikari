<script lang="ts">
  import { fetchHistory, TRANSFER_KEYS } from '../lib/api';
  import { i18n, t, borderName } from '../lib/i18n.svelte';
  import { formatMw, formatPercent } from '../lib/format';
  import { live } from '../lib/live.svelte';
  import type { History, HistoryRange } from '../lib/model';
  import { borderStates, netPosition, quietBorders } from '../lib/transfers';
  import { pollWhileVisible } from '../lib/poll';
  import TransferMap from '../components/TransferMap.svelte';
  import BorderCard from '../components/BorderCard.svelte';
  import HistoryChart from '../components/HistoryChart.svelte';
  import DataHeader from '../components/DataHeader.svelte';
  import RangeChips from '../components/RangeChips.svelte';
  import TransmissionCard from '../components/TransmissionCard.svelte';
  import { borderOutages } from '../lib/outages';

  const HISTORY_MS = 3 * 60_000;

  let history = $state<History | null>(null);
  let history24h = $state<History | null>(null);
  let range = $state<HistoryRange>('24h');

  async function loadHistory(r: HistoryRange) {
    try {
      const h = await fetchHistory(TRANSFER_KEYS, r, 'transfers');
      if (r !== range) return;
      history = h;
      if (r === '24h') history24h = h;
      else if (!history24h) history24h = await fetchHistory(TRANSFER_KEYS, '24h');
    } catch {
      // The chart keeps what it has; the snapshot error note covers a dead server.
    }
  }

  $effect(() => {
    const r = range;
    return pollWhileVisible(() => loadHistory(r), HISTORY_MS);
  });

  const states = $derived(borderStates(live.snapshot, live.now));
  const quiet = $derived(quietBorders(states, history24h));
  const cards = $derived(states.filter((s) => !quiet.has(s.border.code)));
  const net = $derived(netPosition(states, live.snapshot?.consumptionMw));
  const anyStale = $derived(states.some((s) => s.stale));
  const outagesByBorder = $derived(borderOutages(live.snapshot));
</script>

<DataHeader title={t('transfersTitle')} />

<div class="grid">
  <section class="map card">
    <TransferMap {states} />
    <p class="muted small">{t('mapLegend')}</p>
  </section>

  <section class="side">
    {#if net}
      <div class={['card net', { stale: net.stale }]}>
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
      <BorderCard {state} now={live.now} outages={outagesByBorder.get(state.border.code) ?? []} />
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
    <RangeChips bind:range label={t('historyTitle')} />
  </div>
  <HistoryChart {history} />
  <p class="muted small">{t('historyHint')}</p>
</section>

<TransmissionCard />

<style>
  .head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 12px; }
  h3 { font-size: 1rem; }
  .grid { display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(0, 1fr); gap: 16px; margin-bottom: 16px; }
  .side { display: flex; flex-direction: column; gap: 10px; }
  .map p { margin: 8px 0 0; }
  .net .big { font-size: 1.6rem; font-weight: 700; }
  .net.stale .big { color: var(--faint); }
  .history p { margin: 8px 0 0; }
  @media (max-width: 800px) {
    .grid { grid-template-columns: minmax(0, 1fr); }
  }
</style>
