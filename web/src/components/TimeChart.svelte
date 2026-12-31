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
  import { isGap, usualStep } from '../lib/series';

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
    format,
    band,
    markOutside = false,
    nowLine,
    yMin,
    minRange = 0,
    stepped = false,
    thresholds = [],
    fontPx = 0,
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
    /** Formats a value without its unit; defaults to whole numbers. */
    format?: (v: number, lang: string) => string;
    /** A shaded range of normal values, such as 49.9–50.1 Hz. */
    band?: [number, number];
    /** Put a red dot on every reading outside [band], so a one-minute dip is seen in a week of data. */
    markOutside?: boolean;
    /** Epoch seconds of a vertical "now" line, for charts that reach into the forecast. */
    nowLine?: number;
    /** Where the y axis starts, such as 0 for power that is never negative. */
    yMin?: number;
    /** The y axis spans at least this much, so a flat line does not look jumpy. */
    minRange?: number;
    /** Draw steps instead of lines (values that hold for a period, such as prices). */
    stepped?: boolean;
    /** Dashed horizontal lines at alert levels, always inside the y range. A color may be a CSS variable name such as '--warn'. */
    thresholds?: { value: number; color: string }[];
    /** Axis label size in px, for big screens; 0 keeps uPlot's default. */
    fontPx?: number;
  } = $props();

  const fmt = (v: number, lang: string) => (format ? format(v, lang) : formatMw(v, lang as 'fi' | 'en'));

  const tz = 'Europe/Helsinki';
  let el: HTMLDivElement;
  let width = $state(600);
  let only = $state<string | null>(null);
  let hover = $state<{ left: number; time: Date; rows: { label: string; color: string; value: number | null }[] } | null>(null);

  const present = $derived(lines.filter((l) => l.t.length > 0));
  /** Drawing order: a stacked chart paints its top layer first so the lower ones cover it. */
  const drawn = $derived(stacked ? [...present].reverse() : present);

  /**
   * A line's points with a null after each real gap (longer than four of its usual steps), so
   * an outage shows as a gap and is not bridged.
   */
  function withGaps(l: ChartLine): { t: number[]; v: (number | null)[]; shown: (number | null)[] } {
    const step = usualStep(l.t);
    const t: number[] = [];
    const v: (number | null)[] = [];
    const shown: (number | null)[] = [];
    l.t.forEach((x, i) => {
      if (i > 0 && isGap(l.t, i, step)) {
        t.push(l.t[i - 1] + step);
        v.push(null);
        shown.push(null);
      }
      t.push(x);
      v.push(l.v[i] ?? null);
      shown.push((l.shown ?? l.v)[i] ?? null);
    });
    return { t, v, shown };
  }

  /**
   * Merges the series onto one time axis, as uPlot wants. A time that only other series have
   * is left undefined, which uPlot draws across; a null is a real gap.
   */
  const merged = $derived.by(() => {
    if (drawn.length === 0) return null;
    const lines = drawn.map(withGaps);
    const xs = [...new Set(lines.flatMap((l) => l.t))].sort((a, b) => a - b);
    const index = new Map(xs.map((x, i) => [x, i]));
    const cols = (pick: (l: (typeof lines)[number]) => (number | null)[]) =>
      lines.map((l) => {
        const col: (number | null | undefined)[] = new Array(xs.length).fill(undefined);
        const vals = pick(l);
        l.t.forEach((x, i) => (col[index.get(x)!] = vals[i]));
        return col;
      });
    return { xs, v: cols((l) => l.v), shown: cols((l) => l.shown) };
  });

  /** The value at [idx], or for a series without a point there, its latest one before it. */
  function heldAt(col: (number | null | undefined)[], idx: number): number | null {
    for (let i = idx; i >= 0 && idx - i < 30; i--) if (col[i] !== undefined) return col[i] ?? null;
    return null;
  }

  const data = $derived(merged ? ([merged.xs, ...merged.v] as AlignedData) : null);
  /** Tooltip values on the same axis as [data]. */
  const shownCols = $derived(merged?.shown ?? []);

  // Read at the chart, so a parent (such as an alerting tile) can redefine the colours.
  const cssVar = (name: string) => getComputedStyle(el).getPropertyValue(name).trim() || '#888';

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
    // A view can also switch the theme with data-theme on <html>.
    const mo = new MutationObserver(onChange);
    mo.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
    return () => {
      mq.removeEventListener('change', onChange);
      mo.disconnect();
    };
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
    const font = fontPx ? { font: `${fontPx}px system-ui, sans-serif` } : {};
    const scale = fontPx ? fontPx / 12 : 1;
    const opts: Options = {
      width,
      height: h,
      tzDate: (ts) => uPlot.tzDate(new Date(ts * 1000), tz),
      legend: { show: false },
      cursor: { points: { size: 6 }, drag: { x: false, y: false } },
      scales: {
        x: { time: true, range: [lo, hi] },
        y: {
          range: (_u, min, max) => {
            if (stacked) return [0, Math.max(100, max * 1.05)];
            if (min == null || max == null) return [0, 1];
            let a = min;
            let b = max;
            if (band) {
              a = Math.min(a, band[0]);
              b = Math.max(b, band[1]);
            }
            for (const th of thresholds) {
              a = Math.min(a, th.value);
              b = Math.max(b, th.value);
            }
            if (yMin != null) {
              // The axis starts at yMin, such as 0 for power that is never negative.
              a = yMin;
              b = Math.max(b, a + minRange);
              return [a, b + (b - a) * 0.08];
            }
            if (b - a < minRange) {
              const mid = (a + b) / 2;
              a = mid - minRange / 2;
              b = mid + minRange / 2;
            }
            const pad = (b - a) * 0.08 || 1;
            return [a - pad, b + pad];
          },
        },
      },
      axes: [
        { ...font, stroke: muted, grid, ticks: { show: false }, size: 50 * scale, space: 50 * scale, values: (_, vals) => timeLabels(vals, lang, hi - lo) },
        { ...font, stroke: muted, grid, ticks: { show: false }, size: 60 * scale, space: 30 * scale, values: (_, vals) => vals.map((v) => fmt(v, lang)) },
      ],
      series: [
        {},
        ...drawn.map((l, i) => ({
          label: l.label,
          stroke: l.color,
          width: (stacked ? 1 : 2) * scale,
          fill: stacked ? fillOf(l.color) : undefined,
          dash: l.dashed ? [6, 4] : undefined,
          show: visible[i],
          spanGaps: false,
          paths: stepped ? uPlot.paths.stepped!({ align: 1 }) : undefined,
        })),
      ],
      hooks: {
        drawAxes: [
          (u) => {
            if (!band) return;
            const top = u.valToPos(band[1], 'y', true);
            const bottom = u.valToPos(band[0], 'y', true);
            u.ctx.save();
            u.ctx.fillStyle = cssVar('--chart-band');
            u.ctx.fillRect(u.bbox.left, top, u.bbox.width, bottom - top);
            u.ctx.restore();
          },
          (u) => {
            for (const th of thresholds) {
              const y = u.valToPos(th.value, 'y', true);
              if (y < u.bbox.top || y > u.bbox.top + u.bbox.height) continue;
              u.ctx.save();
              u.ctx.strokeStyle = th.color.startsWith('--') ? cssVar(th.color) : th.color;
              u.ctx.setLineDash([4 * devicePixelRatio, 4 * devicePixelRatio]);
              u.ctx.lineWidth = devicePixelRatio;
              u.ctx.beginPath();
              u.ctx.moveTo(u.bbox.left, y);
              u.ctx.lineTo(u.bbox.left + u.bbox.width, y);
              u.ctx.stroke();
              u.ctx.restore();
            }
          },
          (u) => {
            if (nowLine == null) return;
            const x = u.valToPos(nowLine, 'x', true);
            if (x < u.bbox.left || x > u.bbox.left + u.bbox.width) return;
            u.ctx.save();
            u.ctx.strokeStyle = 'rgba(128,128,128,0.7)';
            u.ctx.setLineDash([4 * devicePixelRatio, 4 * devicePixelRatio]);
            u.ctx.lineWidth = devicePixelRatio;
            u.ctx.beginPath();
            u.ctx.moveTo(x, u.bbox.top);
            u.ctx.lineTo(x, u.bbox.top + u.bbox.height);
            u.ctx.stroke();
            u.ctx.restore();
          },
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
        draw: [
          (u) => {
            if (!band || !markOutside) return;
            u.ctx.save();
            u.ctx.fillStyle = '#E53935';
            for (let s = 1; s < u.data.length; s++) {
              u.data[s].forEach((v, i) => {
                if (v == null || (v >= band[0] && v <= band[1])) return;
                u.ctx.beginPath();
                u.ctx.arc(u.valToPos(u.data[0][i], 'x', true), u.valToPos(v, 'y', true), 3.5 * scale * devicePixelRatio, 0, 2 * Math.PI);
                u.ctx.fill();
              });
            }
            u.ctx.restore();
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
              .map((l, i) => ({ label: l.label, color: l.color, value: heldAt(shown[i], idx), on: visible[i] }))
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
    <div class={['tip small', { right: hover.left > width / 2 }]} style:left="{hover.left}px">
      <div class="muted">{formatTime(hover.time, i18n.lang, new Date())}</div>
      {#each hover.rows as r (r.label)}
        <div class="tip-row">
          <span class="dot" style:background={r.color}></span>
          <span class="tip-label">{r.label}</span>
          <b>{r.value == null ? '–' : `${fmt(r.value, i18n.lang)} ${unit}`}</b>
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
          class={{ dim: only != null && only !== l.key }}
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
