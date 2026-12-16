<script lang="ts">
  import TimeChart, { type ChartLine } from './TimeChart.svelte';
  import { borderName, t } from '../lib/i18n.svelte';
  import { borders, flowKey } from '../lib/registry';
  import type { History } from '../lib/model';

  let { history }: { history: History | null } = $props();

  const lines = $derived(
    borders
      .map((b): ChartLine | null => {
        const s = history?.series[flowKey(b.code)];
        return s ? { key: b.code, label: borderName(b), color: b.color, t: s.t, v: s.v } : null;
      })
      .filter((l): l is ChartLine => l != null),
  );
</script>

{#if history}
  <TimeChart {lines} zeroLine toggle />
{:else}
  <p class="muted">{t('loading')}</p>
{/if}
