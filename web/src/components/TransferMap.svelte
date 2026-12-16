<script lang="ts">
  import mapUrl from '../../../android/app/src/main/assets/map_base.txt?url';
  import { i18n, t, borderName } from '../lib/i18n.svelte';
  import { formatMw } from '../lib/format';
  import { hiddenOnMap, linkGeography, MAP_H, MAP_W, parseMap, px, py, shapePath, type LinkGeo } from '../lib/map';
  import type { BorderState } from '../lib/transfers';

  let { states }: { states: BorderState[] } = $props();

  let shapes = $state<{ kind: string; d: string }[]>([]);
  $effect(() => {
    fetch(mapUrl)
      .then((r) => r.text())
      .then((text) => (shapes = parseMap(text).map((s) => ({ kind: s.kind, d: shapePath(s) }))));
  });

  const shown = $derived(states.filter((s) => !hiddenOnMap.has(s.border.code) && linkGeography[s.border.code]));

  /** Geometry of one link in viewBox units: shaft, arrow head and leader line. */
  function link(state: BorderState, geo: LinkGeo) {
    const from = { x: px(geo.from[0]), y: py(geo.from[1]) };
    const to = { x: px(geo.to[0]), y: py(geo.to[1]) };
    const [tail, head] = state.direction === 'import' ? [to, from] : [from, to];
    const magnitude = Math.min(1, Math.abs(state.mw ?? 0) / 1500);
    const width = 6 + magnitude * 14;
    const length = Math.hypot(head.x - tail.x, head.y - tail.y);
    const angle = Math.atan2(head.y - tail.y, head.x - tail.x);
    const headLength = state.direction === 'none' ? 0 : Math.min(width * 1.6 + 12, length * 0.6);
    const shaftEnd = { x: head.x - Math.cos(angle) * headLength * 0.8, y: head.y - Math.sin(angle) * headLength * 0.8 };
    const spread = 0.55;
    const arrow =
      headLength === 0
        ? null
        : `M${head.x} ${head.y}` +
          `L${head.x - Math.cos(angle - spread) * headLength} ${head.y - Math.sin(angle - spread) * headLength}` +
          `L${head.x - Math.cos(angle + spread) * headLength} ${head.y - Math.sin(angle + spread) * headLength}Z`;
    const mid = { x: (from.x + to.x) / 2, y: (from.y + to.y) / 2 };
    const label = { x: px(geo.label[0]), y: py(geo.label[1]) };
    return { tail, shaftEnd, width, arrow, mid, label };
  }

  const color = (s: BorderState) =>
    s.mw == null || s.stale || s.border.link === 'NONE' ? 'var(--inactive)' : s.border.color;

  function fill(kind: string) {
    if (kind === 'FI' || kind === 'AX') return 'var(--map-finland)';
    if (kind === 'LAKE') return 'var(--map-sea)';
    return 'var(--map-land)';
  }

  function status(s: BorderState) {
    if (s.border.link === 'NONE' && s.direction === 'none') return t('linkNone');
    if (s.mw == null) return t('noData');
    if (s.direction === 'export') return t('exportShort');
    if (s.direction === 'import') return t('importShort');
    return t('noFlow');
  }

  // Each chip is centred on its label point but kept inside the map, as in the app.
  let mapWidth = $state(0);
  let mapHeight = $state(0);
  let chipSizes = $state<Record<string, { w: number; h: number }>>({});
  const clamp = (v: number, lo: number, hi: number) => Math.max(lo, Math.min(Math.max(lo, hi), v));
  function chipPos(code: string) {
    const geo = linkGeography[code];
    const size = chipSizes[code] ?? { w: 0, h: 0 };
    const cx = (px(geo.label[0]) / MAP_W) * mapWidth;
    const cy = (py(geo.label[1]) / MAP_H) * mapHeight;
    return { x: clamp(cx - size.w / 2, 0, mapWidth - size.w), y: clamp(cy - size.h / 2, 0, mapHeight - size.h) };
  }
</script>

<div class="map" style:aspect-ratio="{MAP_W} / {MAP_H}" bind:clientWidth={mapWidth} bind:clientHeight={mapHeight}>
  <svg viewBox="0 0 {MAP_W} {MAP_H}" role="img" aria-label={t('transfersTitle')}>
    <rect width={MAP_W} height={MAP_H} fill="var(--map-sea)" />
    {#each shapes as s, i (i)}
      <path d={s.d} fill={fill(s.kind)} stroke="var(--map-outline)" stroke-width="1.4" stroke-linejoin="round" />
    {/each}
    <text x={px(26.4)} y={py(63.6)} class="finland" text-anchor="middle" dominant-baseline="middle">
      {t('finland').toUpperCase()}
    </text>
    {#each shown as s (s.border.code)}
      {@const g = link(s, linkGeography[s.border.code])}
      <line x1={g.label.x} y1={g.label.y} x2={g.mid.x} y2={g.mid.y} stroke="var(--map-leader)" stroke-width="2" />
      <line
        x1={g.tail.x} y1={g.tail.y} x2={g.shaftEnd.x} y2={g.shaftEnd.y}
        stroke="rgba(255,255,255,0.7)" stroke-width={g.width + 4} stroke-linecap="round"
      />
      <line
        x1={g.tail.x} y1={g.tail.y} x2={g.shaftEnd.x} y2={g.shaftEnd.y}
        stroke={color(s)} stroke-width={g.width}
        stroke-linecap={s.border.link === 'DC' ? 'butt' : 'round'}
        stroke-dasharray={s.border.link === 'DC' ? '12 6' : undefined}
      />
      {#if g.arrow}
        <path d={g.arrow} fill={color(s)} />
      {/if}
    {/each}
  </svg>
  {#each shown as s (s.border.code)}
    {@const pos = chipPos(s.border.code)}
    <div
      class="chip"
      class:stale={s.stale}
      style:left="{pos.x}px"
      style:top="{pos.y}px"
      bind:clientWidth={null, (w) => (chipSizes[s.border.code] = { w: w ?? 0, h: chipSizes[s.border.code]?.h ?? 0 })}
      bind:clientHeight={null, (h) => (chipSizes[s.border.code] = { w: chipSizes[s.border.code]?.w ?? 0, h: h ?? 0 })}
    >
      <div class="chip-name"><span class="dot" style:background={s.border.color}></span>{borderName(s.border)}</div>
      <div class="chip-value">{s.mw == null ? '–' : t('mw', formatMw(Math.abs(s.mw), i18n.lang))}</div>
      <div class="chip-status">{status(s)}</div>
    </div>
  {/each}
</div>

<style>
  .map { position: relative; width: 100%; border-radius: 12px; overflow: hidden; container-type: inline-size; }
  svg { display: block; width: 100%; height: 100%; }
  .finland { font-size: 44px; font-weight: 700; letter-spacing: 8px; fill: var(--map-label); }
  .chip {
    position: absolute;
    background: color-mix(in srgb, var(--surface) 92%, transparent);
    border-radius: 8px;
    padding: 3px 8px;
    box-shadow: 0 1px 3px rgba(0, 0, 0, 0.25);
    white-space: nowrap;
    line-height: 1.25;
    font-size: clamp(0.62rem, 2.6cqi, 0.8rem);
  }
  .chip-name { display: flex; align-items: center; gap: 4px; }
  .dot { width: 7px; height: 7px; border-radius: 50%; display: inline-block; }
  .chip-value { font-weight: 700; font-size: 1.15em; font-variant-numeric: tabular-nums; }
  .chip.stale .chip-value { color: var(--faint); }
  .chip-status { color: var(--muted); }
</style>
