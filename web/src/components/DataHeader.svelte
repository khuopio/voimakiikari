<script lang="ts">
  import { i18n, t } from '../lib/i18n.svelte';
  import { formatTime } from '../lib/format';
  import { live, refreshSnapshot } from '../lib/live.svelte';
  import { parseTime } from '../lib/transfers';
  import FeedNote from './FeedNote.svelte';

  let { title }: { title: string } = $props();
  const dataTime = $derived(parseTime(live.snapshot?.time));
</script>

<div class="head">
  <h2>{title}</h2>
  {#if dataTime}
    <span class="muted small">{t('dataTime', formatTime(dataTime, i18n.lang, live.now))}</span>
  {/if}
</div>

{#if live.maintenance}
  <div class="card maintenance" role="status">
    <span>
      <strong>{t('maintenanceTitle')}</strong>
      {live.fetchedAt ? t('maintenanceShowing', formatTime(live.fetchedAt, i18n.lang, live.now)) : t('maintenanceNoData')}
    </span>
  </div>
{:else if live.error}
  <div class="card error">
    {#if live.fetchedAt}
      {t('offlineShowing', formatTime(live.fetchedAt, i18n.lang, live.now))}
    {:else}
      {t('errorNoData')}
    {/if}
    <button onclick={refreshSnapshot}>{t('retry')}</button>
  </div>
{:else if !live.snapshot}
  <p class="muted">{t('loading')}</p>
{/if}

<FeedNote status={live.snapshot?.serverStatus} />

<style>
  .head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 12px; }
  h2 { font-size: 1.15rem; }
  .error { margin-bottom: 12px; display: flex; gap: 12px; align-items: center; justify-content: space-between; }
  .maintenance {
    margin-bottom: 12px;
    background: color-mix(in srgb, #1565c0 14%, var(--surface));
  }
  .error button {
    background: none;
    border: 1px solid var(--outline);
    border-radius: 999px;
    padding: 4px 12px;
    cursor: pointer;
  }
</style>
