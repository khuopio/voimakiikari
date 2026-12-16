<script lang="ts">
  import type { Snippet } from 'svelte';
  import { i18n, t } from '../lib/i18n.svelte';
  import { formatTime } from '../lib/format';

  /** One card on the System and Market views: title, headline values, chart, note. */
  let {
    title,
    values = [],
    time = null,
    now,
    note,
    wide = false,
    controls,
    children,
  }: {
    title: string;
    /** [alert] colours a value red, [warn] yellow; [tag] is a short level text under it. */
    values?: { label?: string; text: string; color?: string; stale?: boolean; alert?: boolean; warn?: boolean; tag?: string }[];
    time?: Date | null;
    now: Date;
    note?: string;
    wide?: boolean;
    controls?: Snippet;
    children?: Snippet;
  } = $props();
</script>

<section class="card" class:wide>
  <div class="head">
    <h3>{title}</h3>
    {#if controls}{@render controls()}{/if}
  </div>
  {#if values.length}
    <div class="values">
      {#each values as v, i (i)}
        <div>
          {#if v.label}
            <div class="label small" style:color={v.color}>{v.label}</div>
          {/if}
          <div class="value" class:stale={v.stale} class:alert={v.alert && !v.stale} class:warn={v.warn && !v.alert && !v.stale}>{v.text}</div>
          {#if v.tag && !v.stale}
            <div class="tag small" class:alert={v.alert} class:warn={v.warn && !v.alert}>{v.tag}</div>
          {/if}
        </div>
      {/each}
    </div>
  {/if}
  {#if time}
    <div class="muted small">{t('updatedAt', formatTime(time, i18n.lang, now))}</div>
  {/if}
  {#if children}
    <div class="chart">{@render children()}</div>
  {/if}
  {#if note}
    <p class="muted small">{note}</p>
  {/if}
</section>

<style>
  section { min-width: 0; }
  .wide { grid-column: 1 / -1; }
  .head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
  h3 { font-size: 1rem; }
  .values { display: flex; gap: 24px; flex-wrap: wrap; margin-top: 6px; }
  .label { font-weight: 600; }
  .value { font-size: 1.6rem; font-weight: 700; font-variant-numeric: tabular-nums; }
  .stale { color: var(--faint); }
  .alert { color: var(--import); }
  .warn { color: var(--warn); }
  .tag { font-weight: 600; }
  .chart { margin-top: 12px; }
  p { margin: 10px 0 0; line-height: 1.4; }
</style>
