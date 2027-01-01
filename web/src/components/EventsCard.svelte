<script lang="ts">
  import { changeMw, roundTens, scheduleIsBig, topChanges } from '../lib/events';
  import { formatChange, formatMw, formatNumber, formatTime } from '../lib/format';
  import { i18n, localName, t, type Key } from '../lib/i18n.svelte';
  import { live } from '../lib/live.svelte';
  import type { FrequencyEvent, NordicOutage, SeriesChange } from '../lib/model';
  import { borders, productionTypes } from '../lib/registry';

  /** Frequency deviations with their likely causes, newest first. */
  let {
    events,
    failed = false,
    limit = Infinity,
    heading = true,
  }: {
    /** Null while loading. */
    events: FrequencyEvent[] | null;
    failed?: boolean;
    /** How many are listed until "show all" is pressed. */
    limit?: number;
    heading?: boolean;
  } = $props();

  let all = $state(false);
  const shown = $derived(all ? (events ?? []) : (events ?? []).slice(0, limit));
  const lang = $derived(i18n.lang);

  const CAUSES: Record<string, Key> = {
    finland: 'eventCauseFinland',
    partly: 'eventCausePartly',
    elsewhere: 'eventCauseElsewhere',
  };
  const BOUNDARIES: Record<string, Key> = { day: 'eventAtDay', hour: 'eventAtHour', quarter: 'eventAtQuarter' };

  const cause = (e: FrequencyEvent) => t(CAUSES[e.cause ?? ''] ?? (e.settled === false ? 'eventCausePending' : 'eventCauseUnknown'));

  function share(e: FrequencyEvent): string | null {
    if (e.finlandMw == null || e.neededMw == null) return null;
    const needed = formatMw(roundTens(e.neededMw), lang);
    const finland = roundTens(e.finlandMw);
    return finland > 0 ? t('eventShare', formatMw(finland, lang), needed) : t('eventDamped', needed);
  }

  function seriesName(key: string): string {
    if (key === 'sys.consumption') return t('consumption').toLowerCase();
    const border = borders.find((b) => key === `flow.${b.code}`);
    if (border) return t('eventExport', localName(border));
    const type = productionTypes.find((p) => p.series === key);
    return type ? localName(type).toLowerCase() : key;
  }
  const change = (c: SeriesChange) => `${seriesName(c.key)} ${formatChange(changeMw(c), lang)} MW`;
  const outage = (o: NordicOutage) =>
    [o.link ? t('eventLink', o.place) : o.place, o.name === o.place ? null : o.name, o.mw == null ? null : t('mw', formatMw(o.mw, lang))]
      .filter(Boolean)
      .join(' ');

  function schedule(e: FrequencyEvent): string | null {
    const s = e.schedule;
    if (s?.netChangeMw == null || !s.links.length) return null;
    const signed = (mw: number) => formatChange(mw, lang);
    const top = s.links[0];
    return [
      t('eventSchedule', signed(s.netChangeMw), `${top.name} ${signed(top.afterMw - top.beforeMw)} MW`, s.rank ?? '–', s.of ?? '–'),
      scheduleIsBig(e) == null ? null : t(scheduleIsBig(e) ? 'eventScheduleBig' : 'eventScheduleSmall'),
      s.missing?.length ? t('eventScheduleMissing', s.missing.join(', ')) : null,
    ].filter((x) => x != null).join(' ');
  }

  function details(e: FrequencyEvent): string[] {
    const top = topChanges(e);
    return [
      share(e),
      e.marketBoundary ? t(BOUNDARIES[e.marketBoundary]) : null,
      schedule(e),
      top.length ? t('eventChanges', top.map(change).join(', ')) + '.' : null,
      !e.nordic ? null : e.nordic.outages.length ? t('eventOutages', e.nordic.outages.map(outage).join('; ')) + '.' : e.nordic.failed ? null : t('eventNoOutages'),
      e.nordic?.failed ? t('eventOutagesPartial') : null,
    ].filter((s) => s != null);
  }
</script>

<section class="card events">
  {#if heading}<h3>{t('eventsTitle')}</h3>{/if}
  {#if events == null}
    <p class="muted">{failed ? t('eventsUnavailable') : t('loading')}</p>
  {:else}
    {#if events.length === 0}<p class="muted">{t('eventsNone')}</p>{/if}
    {#each shown as e (e.start)}
      <div class="event">
        <div class="line">
          <span class={['badge', { red: e.readingsOutside }]}>{t(!e.readingsOutside ? 'eventJump' : e.direction === 'over' ? 'eventOver' : 'eventUnder')}</span>
          <span class="time">{formatTime(new Date(e.start), lang, live.now)}</span>
          <span class="hz">{formatNumber(e.extremeHz, lang, 3)} Hz</span>
          {#if e.readingsOutside}<span class="muted small">{t('eventMinutes', e.readingsOutside)}</span>{/if}
          <span class="cause">{cause(e)}</span>
        </div>
        <p class="muted small">{details(e).join(' ')}</p>
      </div>
    {/each}
    {#if events.length > shown.length}
      <button class="all" onclick={() => (all = true)}>{t('eventsShowAll', events.length)}</button>
    {/if}
    <p class="muted small note">{t('eventsNote')}</p>
  {/if}
</section>

<style>
  .events { margin-top: 16px; }
  h3 { font-size: 1rem; margin-bottom: 8px; }
  .event { padding: 8px 0; border-top: 1px solid var(--outline); }
  .line { display: flex; align-items: baseline; gap: 4px 10px; flex-wrap: wrap; }
  .time, .hz { font-weight: 700; font-variant-numeric: tabular-nums; white-space: nowrap; }
  .cause { font-weight: 600; margin-left: auto; }
  .badge { font-size: 0.75rem; padding: 1px 6px; border-radius: 4px; background: var(--outline); white-space: nowrap; }
  .badge.red { background: #c62828; color: #fff; }
  p { margin: 4px 0 0; line-height: 1.4; }
  .all { background: none; border: 1px solid var(--outline); border-radius: 999px; padding: 0.3rem 0.8rem; font-size: 0.8rem; cursor: pointer; color: inherit; margin: 4px 0; }
  .note { margin-top: 10px; }
  @media (max-width: 600px) {
    .cause { margin-left: 0; flex-basis: 100%; }
  }
</style>
