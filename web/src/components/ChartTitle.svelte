<script lang="ts">
  import { t } from '../lib/i18n.svelte';

  /** A chart's title as a button that opens the chart in a window. */
  let { title, onopen }: { title: string; onopen: () => void } = $props();
</script>

<button aria-haspopup="dialog" title={t('chartOpen')} onclick={onopen}>
  <span>{title}</span>
  <svg viewBox="0 0 10 10" aria-hidden="true"><path d="M6 1h3v3M9 1 5.8 4.2M4 9H1V6M1 9l3.2-3.2" /></svg>
</button>

<style>
  button { display: flex; align-items: center; gap: 0.35rem; max-width: 100%; background: none; border: none; padding: 0; text-align: left; cursor: pointer; }
  button:hover span { text-decoration: underline; }
  :global(.wall.idle) button { cursor: none; }
  span { min-width: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  svg { flex: none; width: 0.65em; height: 0.65em; fill: none; stroke: currentColor; stroke-width: 1.2; opacity: 0.7; }
</style>
