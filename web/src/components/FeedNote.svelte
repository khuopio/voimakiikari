<script lang="ts">
  import type { Snapshot } from '../lib/model';
  import { t } from '../lib/i18n.svelte';

  let { status }: { status: Snapshot['serverStatus'] } = $props();
  const state = $derived(status?.fingrid?.state);
</script>

{#if state === 'degraded' || state === 'paused'}
  <p class="note small">{state === 'paused' ? t('feedPaused') : t('feedDegraded')}</p>
{/if}

<style>
  .note {
    margin: 0 0 12px;
    padding: 6px 10px;
    border-radius: 8px;
    background: color-mix(in srgb, #f9a825 20%, transparent);
  }
</style>
