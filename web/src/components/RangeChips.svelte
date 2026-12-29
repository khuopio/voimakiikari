<script lang="ts">
  import { t, type Key } from '../lib/i18n.svelte';
  import { HISTORY_RANGES, type HistoryRange } from '../lib/model';

  let { range = $bindable(), label }: { range: HistoryRange; label: string } = $props();
  const names: Record<HistoryRange, Key> = { '6h': 'range6h', '24h': 'range24h', '7d': 'range7d' };
</script>

<div class="ranges" role="group" aria-label={label}>
  {#each HISTORY_RANGES as r (r)}
    <button class={{ active: range === r }} aria-pressed={range === r} onclick={() => (range = r)}>{t(names[r])}</button>
  {/each}
</div>

<style>
  .ranges { display: flex; gap: 6px; }
  button {
    background: none;
    border: 1px solid var(--outline);
    border-radius: 999px;
    padding: 4px 12px;
    cursor: pointer;
  }
  button.active { background: var(--primary); color: var(--on-primary); border-color: var(--primary); }
</style>
