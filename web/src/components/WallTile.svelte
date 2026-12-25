<script lang="ts">
  import type { Snippet } from 'svelte';

  /**
   * A control room panel that fills its grid cell. The body is measured and its size handed
   * to [children], so a chart can be drawn exactly as tall as the space left.
   */
  let {
    title,
    legend = [],
    headline,
    legendNote,
    bodyHeight,
    children,
  }: {
    title: string;
    legend?: { label: string; color: string; dashed?: boolean }[];
    headline?: Snippet;
    /** A figure at the right end of the legend row. */
    legendNote?: Snippet;
    /** A fixed body height (CSS length) instead of sharing the column's height. */
    bodyHeight?: string;
    children: Snippet<[number, number]>;
  } = $props();

  let width = $state(0);
  let height = $state(0);
</script>

<section class="tile" class:fixed={bodyHeight} style:--body-h={bodyHeight}>
  <div class="head">
    <h3>{title}</h3>
    {#if headline}<div class="headline">{@render headline()}</div>{/if}
  </div>
  {#if legend.length}
    <div class="legend">
      {#each legend as l (l.label)}
        <span><i class:dashed={l.dashed} style:--c={l.color}></i>{l.label}</span>
      {/each}
      {#if legendNote}<div class="legend-note">{@render legendNote()}</div>{/if}
    </div>
  {/if}
  <div class="body" bind:clientWidth={width} bind:clientHeight={height}>
    <div class="inner">
      {#if width > 0 && height > 0}{@render children(width, height)}{/if}
    </div>
  </div>
</section>

<style>
  .tile {
    display: flex;
    flex-direction: column;
    min-height: 0;
    min-width: 0;
    flex: 1 1 0;
    background: var(--surface);
    border: 1px solid var(--outline);
    border-radius: 0.6rem;
    padding: 0.6rem 0.8rem 0.4rem;
    overflow: hidden;
  }
  .head { display: flex; align-items: baseline; justify-content: space-between; gap: 0.8rem; }
  h3 { font-size: 0.95rem; font-weight: 600; color: var(--muted); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .headline { white-space: nowrap; font-variant-numeric: tabular-nums; }
  .legend { display: flex; flex-wrap: wrap; gap: 0.2rem 0.9rem; font-size: 0.75rem; color: var(--muted); margin-top: 0.15rem; }
  .legend span { display: inline-flex; align-items: center; gap: 0.35rem; }
  .legend i { width: 0.9rem; height: 0; border-top: 0.18rem solid var(--c); display: inline-block; }
  .legend-note { margin-left: auto; font-size: 0.95rem; font-weight: 600; line-height: 1.1; color: var(--on-surface); white-space: nowrap; font-variant-numeric: tabular-nums; }
  .legend i.dashed { border-top-style: dashed; }
  .body { position: relative; flex: 1 1 0; min-height: 0; margin-top: 0.3rem; }
  .inner { position: absolute; inset: 0; }
  .tile.fixed { flex: none; }
  .tile.fixed .body { flex: none; height: var(--body-h); }
</style>
