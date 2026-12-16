<script lang="ts">
  import type { Points } from '../lib/series';

  let { points, color, width = 96, height = 36 }: { points: Points; color: string; width?: number; height?: number } = $props();

  const d = $derived.by(() => {
    const n = points.t.length;
    if (n < 2) return '';
    const t0 = points.t[0];
    const tSpan = points.t[n - 1] - t0 || 1;
    let lo = Math.min(...points.v);
    let hi = Math.max(...points.v);
    // A flat line sits in the middle instead of on an edge.
    if (hi - lo < 1) {
      lo -= 1;
      hi += 1;
    }
    const x = (t: number) => ((t - t0) / tSpan) * (width - 2) + 1;
    const y = (v: number) => height - 2 - ((v - lo) / (hi - lo)) * (height - 4);
    return points.t.map((t, i) => `${i ? 'L' : 'M'}${x(t).toFixed(1)} ${y(points.v[i]).toFixed(1)}`).join('');
  });
</script>

<svg {width} {height} viewBox="0 0 {width} {height}" aria-hidden="true">
  {#if d}
    <path {d} fill="none" stroke={color} stroke-width="2" stroke-linejoin="round" stroke-linecap="round" />
  {/if}
</svg>
