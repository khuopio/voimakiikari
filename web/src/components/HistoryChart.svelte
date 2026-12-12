<script lang="ts">
  import uPlot, { type AlignedData, type Options } from 'uplot';
  import 'uplot/dist/uPlot.min.css';
  import { i18n, t, borderName } from '../lib/i18n.svelte';
  import { formatMw } from '../lib/format';
  import { borders, flowKey } from '../lib/registry';
  import type { History } from '../lib/model';

  let { history }: { history: History | null } = $props();

  let el: HTMLDivElement;
  let width = $state(600);
  /** A border shown alone, or null for all. */
  let only = $state<string | null>(null);

  const present = $derived(borders.filter((b) => (history?.series[flowKey(b.code)]?.t.length ?? 0) > 0));

  /** Merges the series onto one time axis, as uPlot wants. */
  const data = $derived.by((): AlignedData | null => {
    if (!history || present.length === 0) return null;
    const times = new Set<number>();
    for (const b of present) for (const x of history.series[flowKey(b.code)].t) times.add(x);
    const xs = [...times].sort((a, b) => a - b);
    const index = new Map(xs.map((x, i) => [x, i]));
    const ys = present.map((b) => {
      const s = history.series[flowKey(b.code)];
      const col: (number | null)[] = new Array(xs.length).fill(null);
      s.t.forEach((x, i) => (col[index.get(x)!] = s.v[i] ?? null));
      return col;
    });
    return [xs, ...ys];
  });

  const tz = 'Europe/Helsinki';

  /** Canvas cannot read CSS variables, so the theme colours are looked up when drawing. */
  const cssVar = (name: string) => getComputedStyle(document.documentElement).getPropertyValue(name).trim() || '#888';

  /** Time labels in Finnish time: clock times, or dates when the chart spans days. */
  function timeLabels(vals: number[], lang: string, spanSeconds: number): string[] {
    const locale = lang === 'fi' ? 'fi-FI' : 'en-GB';
    const fmt =
      spanSeconds > 3 * 86400
        ? new Intl.DateTimeFormat(locale, { timeZone: tz, day: 'numeric', month: 'numeric' })
        : new Intl.DateTimeFormat(locale, { timeZone: tz, hour: '2-digit', minute: '2-digit' });
    // Leave out a label that repeats the one before (two ticks on the same day).
    return vals.map((v) => fmt.format(new Date(v * 1000))).map((x, i, all) => (i > 0 && all[i - 1] === x ? '' : x));
  }

  // Re-draw when the colour scheme changes.
  let scheme = $state(0);
  $effect(() => {
    const mq = matchMedia('(prefers-color-scheme: dark)');
    const onChange = () => scheme++;
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  });

  $effect(() => {
    if (!data) return;
    const lang = i18n.lang;
    void scheme;
    const muted = cssVar('--muted');
    const grid = { stroke: 'rgba(128,128,128,0.15)' };
    const xs = data[0] as number[];
    const span = xs.length > 1 ? xs[xs.length - 1] - xs[0] : 0;
    const opts: Options = {
      width,
      height: Math.max(220, Math.min(360, width * 0.45)),
      tzDate: (ts) => uPlot.tzDate(new Date(ts * 1000), tz),
      legend: { show: false },
      cursor: { points: { size: 6 } },
      scales: { x: { time: true } },
      axes: [
        { stroke: muted, grid, ticks: { show: false }, values: (_, vals) => timeLabels(vals, lang, span) },
        {
          stroke: muted,
          grid,
          ticks: { show: false },
          size: 56,
          values: (_, vals) => vals.map((v) => formatMw(v, lang)),
        },
      ],
      series: [
        {},
        ...present.map((b) => ({
          label: borderName(b),
          stroke: b.color,
          width: 2,
          show: only == null || only === b.code,
          spanGaps: false,
          value: (_: uPlot, v: number | null) => (v == null ? '–' : `${formatMw(v, lang)} MW`),
        })),
      ],
      hooks: {
        // A zero line, shared by every border.
        drawAxes: [
          (u) => {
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
</script>

<div class="chart" bind:this={el}></div>
{#if !data}
  <p class="muted">{history ? t('historyEmpty') : t('loading')}</p>
{/if}
<div class="legend">
  {#each present as b (b.code)}
    <button
      class:dim={only != null && only !== b.code}
      aria-pressed={only === b.code}
      onclick={() => (only = only === b.code ? null : b.code)}
    >
      <span class="dot" style:background={b.color}></span>{borderName(b)}
    </button>
  {/each}
</div>

<style>
  .chart { width: 100%; min-height: 1px; }
  .legend { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
  .legend button {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    background: none;
    border: 1px solid var(--outline);
    border-radius: 999px;
    padding: 3px 10px;
    font-size: 0.8rem;
    cursor: pointer;
  }
  .legend button.dim { opacity: 0.4; }
  .dot { width: 8px; height: 8px; border-radius: 50%; }
</style>
