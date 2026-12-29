<script lang="ts">
  import { fetchOutages } from '../lib/api';
  import { borderName, i18n, t } from '../lib/i18n.svelte';
  import { formatMw, formatTime } from '../lib/format';
  import { live } from '../lib/live.svelte';
  import type { OutageList, TransmissionOutage } from '../lib/model';
  import { groupTransmission } from '../lib/outages';
  import { pollWhileVisible } from '../lib/poll';
  import { borders } from '../lib/registry';

  let list = $state<OutageList | null>(null);
  async function load() {
    try {
      list = await fetchOutages(7);
    } catch {
      // Keep what is shown.
    }
  }
  $effect(() => pollWhileVisible(load, 5 * 60_000));

  // Older servers send no transmission list; then the card stays hidden.
  const groups = $derived(list?.transmission ? groupTransmission(list.transmission, live.now) : null);
  const time = (iso: string | null | undefined) => (iso ? formatTime(new Date(iso), i18n.lang, live.now) : '?');
  const name = (code: string | null | undefined) => {
    const b = borders.find((x) => x.code === code);
    return b ? borderName(b) : (code ?? '?');
  };
  const route = (o: TransmissionOutage) =>
    o.direction === 'export' ? t('transmissionExport', name(o.border)) : t('transmissionImport', name(o.border));
  const size = (o: TransmissionOutage) =>
    o.availableMw != null
      ? t('transmissionAvailable', formatMw(o.availableMw, i18n.lang))
      : o.minAvailableMw != null
        ? t('transmissionAvailableUpTo', formatMw(o.minAvailableMw, i18n.lang))
        : '';
</script>

{#if groups}
  <section class="card transmission">
    <h3>{t('transmissionTitle')}</h3>
    {#if groups.active.length === 0 && groups.upcoming.length === 0}
      <p class="muted small">{t('transmissionNone')}</p>
    {/if}
    {#each [{ title: t('outagesNow'), items: groups.active }, { title: t('outagesUpcoming'), items: groups.upcoming }] as g (g.title)}
      {#if g.items.length > 0}
        <h4>{g.title}</h4>
        {#each g.items as o (o.id)}
          <div class="outage">
            <div class="line">
              <span class={['badge', { red: o.planned === false }]}>{o.planned === false ? t('outageUnplanned') : t('outagePlanned')}</span>
              <span class="name">{route(o)}</span>
              <span class="mw">{size(o)}</span>
            </div>
            <div class="muted small">
              {(o.assets ?? []).join(', ')}{(o.assets ?? []).length ? ' · ' : ''}{t('outageFromTo', time(o.start), time(o.end))}{o.reason ? ` · ${o.reason}` : ''}
            </div>
          </div>
        {/each}
      {/if}
    {/each}
    <p class="muted small note">{t('transmissionNote')}</p>
  </section>
{/if}

<style>
  .transmission { margin-top: 16px; }
  h3 { font-size: 1rem; margin-bottom: 8px; }
  h4 { font-size: 0.9rem; margin: 12px 0 4px; }
  .outage { padding: 6px 0; border-top: 1px solid var(--outline); }
  .line { display: flex; align-items: baseline; gap: 8px; flex-wrap: wrap; }
  .name { flex: 1; font-weight: 600; min-width: 10em; }
  .mw { font-weight: 700; font-variant-numeric: tabular-nums; white-space: nowrap; }
  .badge { font-size: 0.75rem; padding: 1px 6px; border-radius: 4px; background: var(--outline); white-space: nowrap; }
  .badge.red { background: #c62828; color: #fff; }
  .note { margin: 10px 0 0; }
</style>
