<script lang="ts">
  import { fetchOutages } from '../lib/api';
  import { i18n, t } from '../lib/i18n.svelte';
  import { formatMw, formatTime } from '../lib/format';
  import { live } from '../lib/live.svelte';
  import type { Outage, OutageList } from '../lib/model';
  import { fuelName, groupOutages, hasFuel, outageLevel, outageName } from '../lib/outages';
  import { pollWhileVisible } from '../lib/poll';

  /** Only outages of these fuels; all of them when left out. */
  let { fuels = null }: { fuels?: string[] | null } = $props();

  let list = $state<OutageList | null>(null);
  let failed = $state(false);

  async function load() {
    try {
      list = await fetchOutages(7);
      failed = false;
    } catch {
      failed = list == null;
    }
  }
  $effect(() => pollWhileVisible(load, 5 * 60_000));

  const groups = $derived(groupOutages((list?.outages ?? []).filter((o) => hasFuel(o, fuels)), live.now));
  const sum = (os: Outage[]) => os.reduce((s, o) => s + (o.unavailableMw ?? 0), 0);
  const summary = $derived(
    fuels
      ? { count: groups.active.length, unavailableMw: sum(groups.active), unplannedMw: sum(groups.active.filter((o) => o.planned === false)) }
      : live.snapshot?.outages,
  );
  const time = (iso: string | null | undefined) => (iso ? formatTime(new Date(iso), i18n.lang, live.now) : '?');
  const mw = (v: number | null | undefined) => formatMw(v ?? 0, i18n.lang);
  const size = (o: Outage) =>
    o.unavailableMw != null && o.installedMw != null && o.unavailableMw < o.installedMw - 0.5
      ? t('outageOutOf', mw(o.unavailableMw), mw(o.installedMw))
      : o.unavailableMw != null
        ? t('mw', mw(o.unavailableMw))
        : o.maxUnavailableMw != null
          ? t('outageUpTo', mw(o.maxUnavailableMw))
          : '';
</script>

{#if list || failed}
  <section class="card outages">
    <h3>{t('outagesTitle')}</h3>
    {#if failed}
      <p class="muted">{t('outagesUnavailable')}</p>
    {:else}
      {#if summary && (summary.count ?? 0) > 0}
        <p class="total">{t('outagesTotal', mw(summary.unavailableMw), mw(summary.unplannedMw))}</p>
      {/if}
      <h4>{t('outagesNow')}</h4>
      {#if groups.active.length === 0}
        <p class="muted small">{t('outagesNone')}</p>
      {/if}
      {#each groups.active as o (o.id)}
        <div class="outage">
          <div class="line">
            <span class={['badge', { red: outageLevel(o) === 'red', yellow: outageLevel(o) === 'yellow' }]}>{o.planned === false ? t('outageUnplanned') : t('outagePlanned')}</span>
            <span class="name">{outageName(o)}</span>
            <span class="mw">{size(o)}</span>
          </div>
          <div class="muted small">
            {fuelName(o.fuel, i18n.lang)} · {t('outageFromTo', time(o.start), time(o.end))}{o.reason ? ` · ${o.reason}` : ''}
          </div>
        </div>
      {/each}
      <h4>{t('outagesUpcoming')}</h4>
      {#if groups.upcoming.length === 0}
        <p class="muted small">{t('outagesNoneUpcoming')}</p>
      {/if}
      {#each groups.upcoming as o (o.id)}
        <div class="outage">
          <div class="line">
            <span class={['badge', { red: outageLevel(o) === 'red', yellow: outageLevel(o) === 'yellow' }]}>{o.planned === false ? t('outageUnplanned') : t('outagePlanned')}</span>
            <span class="name">{outageName(o)}</span>
            <span class="mw">{size(o)}</span>
          </div>
          <div class="muted small">
            {fuelName(o.fuel, i18n.lang)} · {t('outageFromTo', time(o.start), time(o.end))}{o.reason ? ` · ${o.reason}` : ''}
          </div>
        </div>
      {/each}
      <p class="muted small note">{t('outagesNote')}</p>
    {/if}
  </section>
{/if}

<style>
  .outages { margin-top: 16px; }
  h3 { font-size: 1rem; margin-bottom: 8px; }
  h4 { font-size: 0.9rem; margin: 12px 0 4px; }
  .total { margin: 0 0 4px; font-weight: 600; }
  .outage { padding: 6px 0; border-top: 1px solid var(--outline); }
  .line { display: flex; align-items: baseline; gap: 8px; flex-wrap: wrap; }
  .name { flex: 1; font-weight: 600; min-width: 10em; }
  .mw { font-weight: 700; font-variant-numeric: tabular-nums; white-space: nowrap; }
  .badge { font-size: 0.75rem; padding: 1px 6px; border-radius: 4px; background: var(--outline); white-space: nowrap; }
  .badge.red { background: #c62828; color: #fff; }
  .badge.yellow { background: #f9a825; color: #000; }
  .note { margin: 10px 0 0; }
</style>
