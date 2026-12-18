<script lang="ts">
  import { i18n } from '../lib/i18n.svelte';
  import { formatNumber } from '../lib/format';
  import type { PriceDay, PricePeriod } from '../lib/market';

  /** Day-ahead prices as bars, one per period, the current one highlighted. */
  let {
    day,
    now,
    convert,
    unit,
    decimals,
    height = 220,
    fontPx = 11,
    readout = true,
    scaleMax,
  }: {
    day: PriceDay;
    now: Date;
    convert: (eurMwh: number) => number;
    unit: string;
    decimals: number;
    height?: number;
    /** Axis label size; bigger on the control room screen. */
    fontPx?: number;
    /** The line under the bars with the price under the pointer or now. */
    readout?: boolean;
    /** Top of the y axis before padding, in shown units, so two days can share one scale. */
    scaleMax?: number;
  } = $props();

  let width = $state(600);
  const left = $derived(fontPx * 4);
  const bottom = $derived(fontPx * 2);
  const top = 8;
  let hovered = $state<PricePeriod | null>(null);

  const nowS = $derived(now.getTime() / 1000);
  const span = $derived(day.periods.length ? day.periods[day.periods.length - 1].end - day.midnight : 24 * 3600);
  const values = $derived(day.periods.map((p) => convert(p.eurMwh)));
  const lo = $derived(Math.min(0, ...values));
  const hi = $derived(Math.max(1, scaleMax ?? 0, ...values) * 1.08);
  const x = (s: number) => left + ((s - day.midnight) / span) * (width - left);
  const y = (v: number) => top + ((hi - v) / (hi - lo)) * (height - top - bottom);
  const ticks = $derived.by(() => {
    const raw = (hi - lo) / 4;
    const mag = 10 ** Math.floor(Math.log10(raw || 1));
    const step = [1, 2, 5, 10].map((m) => m * mag).find((s) => s >= raw) ?? raw;
    const out: number[] = [];
    for (let v = Math.ceil(lo / step) * step; v <= hi; v += step) out.push(Math.round(v / step) * step + 0);
    return out;
  });
  const hours = [0, 3, 6, 9, 12, 15, 18, 21];
  const clock = (s: number) =>
    new Date(s * 1000).toLocaleTimeString(i18n.lang === 'fi' ? 'fi-FI' : 'en-GB', {
      timeZone: 'Europe/Helsinki',
      hour: '2-digit',
      minute: '2-digit',
    });
  const shown = $derived(hovered ?? day.periods.find((p) => p.start <= nowS && nowS < p.end) ?? null);
</script>

<div class="wrap" bind:clientWidth={width} style:--axis-font="{fontPx}px">
  <svg {width} {height} role="img" aria-label={unit} onmouseleave={() => (hovered = null)}>
    {#each ticks as v (v)}
      <line x1={left} x2={width} y1={y(v)} y2={y(v)} class="grid" />
      <text x={left - 6} y={y(v)} class="axis" text-anchor="end" dominant-baseline="middle">{formatNumber(v, i18n.lang, v % 1 ? 1 : 0)}</text>
    {/each}
    {#each hours as h (h)}
      <text x={x(day.midnight + h * 3600)} y={height - fontPx * 0.55} class="axis" text-anchor="middle">{String(h).padStart(2, '0')}</text>
    {/each}
    {#each day.periods as p, i (p.start)}
      {@const v = values[i]}
      {@const current = p.start <= nowS && nowS < p.end}
      <rect
        x={x(p.start) + 0.5}
        width={Math.max(1, x(p.end) - x(p.start) - 1)}
        y={Math.min(y(v), y(0))}
        height={Math.max(1, Math.abs(y(v) - y(0)))}
        class:current
        class:past={p.end <= nowS}
        class:hover={hovered === p}
        role="presentation"
        onmouseenter={() => (hovered = p)}
      />
    {/each}
    <line x1={left} x2={width} y1={y(0)} y2={y(0)} class="zero" />
  </svg>
  {#if readout && shown}
    <div class="readout small">
      {clock(shown.start)}–{clock(shown.end)}: <b>{formatNumber(convert(shown.eurMwh), i18n.lang, decimals)} {unit}</b>
    </div>
  {/if}
</div>

<style>
  .wrap { width: 100%; }
  svg { display: block; max-width: 100%; }
  rect { fill: color-mix(in srgb, var(--primary) 70%, transparent); }
  rect.past { fill: color-mix(in srgb, var(--primary) 35%, transparent); }
  rect.current { fill: #f9a825; }
  rect.hover { fill: var(--primary); }
  .grid { stroke: rgba(128, 128, 128, 0.15); }
  .zero { stroke: rgba(128, 128, 128, 0.6); }
  .axis { fill: var(--muted); font-size: var(--axis-font); }
  .readout { margin-top: 4px; min-height: 1.2em; }
</style>
