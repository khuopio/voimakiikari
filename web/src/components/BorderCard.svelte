<script lang="ts">
  import { i18n, t, borderName } from '../lib/i18n.svelte';
  import { formatMw, formatTime } from '../lib/format';
  import { capacityUse, type BorderState } from '../lib/transfers';
  import type { TransmissionOutage } from '../lib/model';

  /** [outages]: this border's transmission outages in force now. */
  let { state, now, outages = [] }: { state: BorderState; now: Date; outages?: TransmissionOutage[] } = $props();

  const b = $derived(state.border);
  const name = $derived(borderName(b));
  const status = $derived.by(() => {
    if (b.link === 'NONE' && state.direction === 'none') return t('linkNone');
    if (state.mw == null) return t('noData');
    if (state.direction === 'export') return t('exportTo', name);
    if (state.direction === 'import') return t('importFrom', name);
    return t('noFlow');
  });
  const use = $derived(capacityUse(state));
  const intraday = $derived(
    b.hasCapacity && !state.capStale && (state.exportCapMw != null || state.importCapMw != null)
      ? t('capacityLine', state.exportCapMw == null ? '–' : formatMw(state.exportCapMw, i18n.lang), state.importCapMw == null ? '–' : formatMw(state.importCapMw, i18n.lang))
      : null,
  );
  const linkLabel = $derived(b.link === 'AC' ? t('linkAC') : b.link === 'DC' ? t('linkDC') : t('linkNone'));
</script>

<article class={['card', { stale: state.stale }]}>
  <div class="row">
    <span class="dot" style:background={b.color}></span>
    <span class="name">{name}</span>
    <span class="link muted small">{linkLabel}</span>
    <span class="value">{state.mw == null ? '–' : t('mw', formatMw(Math.abs(state.mw), i18n.lang))}</span>
  </div>
  <div class="row muted small">
    <span class={{ export: state.direction === 'export', import: state.direction === 'import' }}>{status}</span>
    {#if state.time}
      <span class="time">{t('updatedAt', formatTime(state.time, i18n.lang, now))}</span>
    {/if}
  </div>
  {#if use != null && b.linkMw != null}
    <div class="bar" title={t('linkCapacity', formatMw(b.linkMw, i18n.lang))}>
      <div class="fill" style:width="{use * 100}%" style:background={b.color}></div>
    </div>
    <div class="muted small">{t('linkCapacity', formatMw(b.linkMw, i18n.lang))}</div>
  {/if}
  {#if intraday}
    <div class="muted small">{intraday}</div>
  {/if}
  {#each outages.filter((o) => o.availableMw != null && o.end) as o (o.id)}
    <div class={['small outage', { red: o.planned === false }]}>
      {t(o.direction === 'export' ? 'borderOutageExport' : 'borderOutageImport', formatMw(o.availableMw ?? 0, i18n.lang), formatTime(new Date(o.end ?? ''), i18n.lang, now))}
    </div>
  {/each}
</article>

<style>
  article { padding: 12px 14px; display: flex; flex-direction: column; gap: 4px; }
  .row { display: flex; align-items: center; gap: 8px; }
  .dot { width: 10px; height: 10px; border-radius: 50%; flex: none; }
  .name { font-weight: 600; }
  .value { margin-left: auto; font-weight: 700; font-size: 1.1rem; font-variant-numeric: tabular-nums; }
  .time { margin-left: auto; }
  .export { color: var(--export); }
  .import { color: var(--import); }
  .stale .value { color: var(--faint); }
  .outage { color: var(--warn); font-weight: 600; }
  .outage.red { color: var(--import); }
  .bar { height: 6px; border-radius: 3px; background: var(--outline); overflow: hidden; margin-top: 4px; }
  .fill { height: 100%; border-radius: 3px; }
</style>
