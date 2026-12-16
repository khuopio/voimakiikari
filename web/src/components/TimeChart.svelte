<script lang="ts" module>
  export interface ChartLine {
    key: string;
    label: string;
    color: string;
    t: number[];
    /** What is drawn (for a stacked chart, the cumulative top). */
    v: (number | null)[];
    /** What the tooltip shows, if not [v]. */
    shown?: (number | null)[];
    dashed?: boolean;
  }
</script>

<script lang="ts">
  import uPlot, { type AlignedData, type Options } from 'uplot';
  import 'uplot/dist/uPlot.min.css';
  import { i18n, t } from '../lib/i18n.svelte';
  import { formatMw, formatTime } from '../lib/format';

  let {
    lines,
    from,
    to,
    zeroLine = false,
    stacked = false,
    toggle = false,
    legend = true,
    height = 0,
    unit = 'MW',
  }: {
    lines: ChartLine[];
    /** X range in epoch seconds; defaults to the data. */
    from?: number;
    to?: number;
    zeroLine?: boolean;
    /** Fill each line down to zero, drawing the last line first, so cumulative lines look stacked. */
    stacked?: boolean;
    /** Click a legend entry to show that line alone. */
    toggle?: boolean;
    legend?: boolean;
    height?: number;
    unit?: string;
  } = $props();

  const tz = 'Europe/Helsinki';
  let el: HTMLDivElement;
  let width = $state(600);
  let only = $state<string | null>(null);
  let hover = $state<{ left: number; time: Date; rows: { label: string; color: string; value: number | null }[] } | null>(null);

  const present = $derived(lines.filter((l) => l.t.length > 0));
  /** Drawing order: a stacked chart paints its top layer first so the lower ones cover it. */
  const drawn = $derived(stacked ? [...present].reverse() : present);

  /** Merges the series onto one time axis, as uPlot wants. */
  const data = $derived.by((): AlignedData | null => {
    if (drawn.length === 0) return null;
    const times = new Set<number>();
    for (const l of drawn) for (const x of l.t) times.add(x);
    const xs = [...times].sort((a, b) => a - b);
    const index = new Map(xs.map((x, i) => [x, i]));
    const cols = (pick: (l: ChartLine) => (number | null)[]) =>
      drawn.map((l) => {
        const col: (number | null)[] = new Array(xs.length).fill(null);
        const vals = pick(l);
        l.t.forEach((x, i) => (col[index.get(x)!] = vals[i] ?? null));
        return col;
      });
    return [xs, ...cols((l) => l.v)];
  });

  /** Tooltip values on the same axis as [data]. */
  const shownCols = $derived.by(() => {
    if (!data) return [];
    const xs = data[0] as number[];
    const index = new Map(xs.map((x, i) => [x, i]));
    return drawn.map((l) => {
      const col: (number | null)[] = new Array(xs.length).fill(null);
      const vals = l.shown ?? l.v;
      l.t.forEach((x, i) => (col[index.get(x)!] = vals[i] ?? null));
      return col;
    });
  });

  const cssVar = (name: string) => getComputedStyle(document.documentElement).getPropertyValue(name).trim() || '#888';

  function timeLabels(vals: number[], lang: string, spanSeconds: number): string[] {
    const locale = lang === 'fi' ? 'fi-FI' : 'en-GB';
    const fmt =
      spanSeconds > 3 * 86400
        ? new Intl.DateTimeFormat(locale, { timeZone: tz, day: 'numeric', month: 'numeric' })
        : new Intl.DateTimeFormat(locale, { timeZone: tz, hour: '2-digit', minute: '2-digit' });
    // Leave out a label that repeats the one before (two ticks on the same day).
    return vals.map((v) => fmt.format(new Date(v * 1000))).map((x, i, all) => (i > 0 && all[i - 1] === x ? '' : x));
  }

  let scheme = $state(0);
  $effect(() => {
    const mq = matchMedia('(prefers-color-scheme: dark)');
    const onChange = () => scheme++;
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  });

  const fillOf = (color: string) => color + 'D9';

  $effect(() => {
    if (!data) return;
    const lang = i18n.lang;
    void scheme;
    const muted = cssVar('--muted');
    const grid = { stroke: 'rgba(128,128,128,0.15)' };
    const xs = data[0] as number[];
    const lo = from ?? xs[0];
    const hi = to ?? xs[xs.length - 1];
    const shown = shownCols;
    const visible = drawn.map((l) => only == null || only === l.key);
    const h = height || Math.max(200, Math.min(340, width * 0.42));
    const opts: Options = {
      width,
      height: h,
      tzDate: (ts) => uPlot.tzDate(new Date(ts * 1000), tz),
      legend: { show: false },
      cursor: { points: { size: 6 }, drag: { x: false, y: false } },
      scales: {
        x: { time: true, range: [lo, hi] },
        y: stacked ? { range: (_u, _min, max) => [0, Math.max(100, max * 1.05)] } : {},
      },
      axes: [
        { stroke: muted, grid, ticks: { show: false }, values: (_, vals) => timeLabels(vals, lang, hi - lo) },
        { stroke: muted, grid, ticks: { show: false }, size: 56, values: (_, vals) => vals.map((v) => formatMw(v, lang)) },
      ],
      series: [
        {},
        ...drawn.map((l, i) => ({
          label: l.label,
          stroke: l.color,
          width: stacked ? 1 : 2,
          fill: stacked ? fillOf(l.color) : undefined,
          dash: l.dashed ? [6, 4] : undefined,
          show: visible[i],
          spanGaps: false,
        })),
      ],
      hooks: {
        drawAxes: [
          (u) => {
            if (!zeroLine) return;
            const y = u.valToPos(0, 'y', true);
            if (y < u.bbox.top || y > u.bbox.top + u.bbox.height) return;
            const ctx = u.ctx;
            ctx.save();
            ctx.strokeStyle = 'rgba(128,128,128,0.6)';
            ctx.lineWidth = devicePixelRatio;
            ctx.beginPath();
            ctx.moveTo(u.bbox.left, y);
            ctx.lineTo(u.bbox.left + u.bbox.width, y);
            ctx.stroke();
            ctx.restore();
          },
        ],
        setCursor: [
          (u) => {
            const idx = u.cursor.idx;
            if (idx == null || u.cursor.left == null || u.cursor.left < 0) {
              hover = null;
              return;
            }
            const rows = drawn
              .map((l, i) => ({ label: l.label, color: l.color, value: shown[i][idx], on: visible[i] }))
              .filter((r) => r.on);
            // Stacked: list top layer first, like the chart reads from top to bottom.
            hover = { left: u.cursor.left + u.bbox.left / devicePixelRatio, time: new Date(xs[idx] * 1000), rows };
          },
        ],
      },
    };
    const plot = new uPlot(opts, data, el);
    return () => plot.destroy();
  });

  $effect(() => {
    const ro = new ResizeObserver(([entry]) => (width = Math.floor(entry.contentRect.width)));
    ro.observe(el);
    return () => ro.disconnect();
  });

  const legendLines = $derived(stacked ? [...present].reverse() : present);
</script>

<div class="wrap" onmouseleave={() => (hover = null)} role="presentation">
  <div class="chart" bind:this={el}></div>
  {#if hover}
    <div class="tip small" class:right={hover.left > width / 2} style:left="{hover.left}px">
      <div class="muted">{formatTime(hover.time, i18n.lang, new Date())}</div>
      {#each hover.rows as r (r.label)}
        <div class="tip-row">
          <span class="dot" style:background={r.color}></span>
          <span class="tip-label">{r.label}</span>
          <b>{r.value == null ? '–' : `${formatMw(r.value, i18n.lang)} ${unit}`}</b>
        </div>
      {/each}
    </div>
  {/if}
</div>
{#if !data}
  <p class="muted">{t('historyEmpty')}</p>
{/if}
{#if legend && present.length > 0}
  <div class="legend">
    {#each legendLines as l (l.key)}
      {#if toggle}
        <button
          class:dim={only != null && only !== l.key}
          aria-pressed={only === l.key}
          onclick={() => (only = only === l.key ? null : l.key)}
        >
          <span class="dot" style:background={l.color}></span>{l.label}
        </button>
      {:else}
        <span class="item"><span class="dot" style:background={l.color}></span>{l.label}</span>
      {/if}
    {/each}
  </div>
{/if}

<style>
  .wrap { position: relative; }
  .chart { width: 100%; min-height: 1px; }
  .tip {
    position: absolute;
    top: 4px;
    transform: translateX(12px);
    pointer-events: none;
    background: var(--surface);
    border: 1px solid var(--outline);
    border-radius: 8px;
    padding: 6px 8px;
    box-shadow: 0 2px 6px rgba(0, 0, 0, 0.2);
    z-index: 2;
    min-width: 150px;
  }
  .tip.right { transform: translateX(calc(-100% - 12px)); }
  .tip-row { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
  .tip-label { flex: 1; }
  .legend { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
  .legend button, .legend .item {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    background: none;
    border: 1px solid var(--outline);
    border-radius: 999px;
    padding: 3px 10px;
    font-size: 0.8rem;
  }
  .legend button { cursor: pointer; }
  .legend button.dim { opacity: 0.4; }
  .dot { width: 8px; height: 8px; border-radius: 50%; flex: none; }
</style>
