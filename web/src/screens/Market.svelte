<script lang="ts">
  import { fetchHistory } from '../lib/api';
  import { i18n, t } from '../lib/i18n.svelte';
  import { formatMw, formatNumber } from '../lib/format';
  import { live } from '../lib/live.svelte';
  import { convertPrice, currentPeriod, priceDays, type PriceUnit } from '../lib/market';
  import type { History } from '../lib/model';
  import { pollWhileVisible } from '../lib/poll';
  import { borders, CAPACITY_BORDERS, capKey, PRICE_KEYS } from '../lib/registry';
  import { between, points, valueAt } from '../lib/series';
  import { borderName } from '../lib/i18n.svelte';
  import { parseTime } from '../lib/transfers';
  import DataHeader from '../components/DataHeader.svelte';
  import Panel from '../components/Panel.svelte';
  import PriceBars from '../components/PriceBars.svelte';
  import TimeChart, { type ChartLine } from '../components/TimeChart.svelte';

  const CAP_KEYS = CAPACITY_BORDERS.flatMap((c) => [capKey(c, 'export'), capKey(c, 'import')]);
  const KEYS = [PRICE_KEYS.dayAhead, PRICE_KEYS.fcrnUp, PRICE_KEYS.fcrnDown, ...CAP_KEYS];
  const UP = '#2E7D32';
  const DOWN = '#C62828';

  let history = $state<History | null>(null);
  async function load() {
    try {
      history = await fetchHistory(KEYS, '24h', 'market');
    } catch {
      // Keep what is shown.
    }
  }
  $effect(() => pollWhileVisible(load, 3 * 60_000));

  const STORAGE = 'voimakiikari.price';
  function saved(): { unit: PriceUnit; vat: boolean } {
    try {
      const s = JSON.parse(localStorage.getItem(STORAGE) ?? '');
      if ((s.unit === 'eurMwh' || s.unit === 'cKwh') && typeof s.vat === 'boolean') return s;
    } catch {
      // First visit or private mode.
    }
    return { unit: 'cKwh', vat: true };
  }
  const initial = saved();
  let unit = $state<PriceUnit>(initial.unit);
  let vat = $state(initial.vat);
  $effect(() => {
    try {
      localStorage.setItem(STORAGE, JSON.stringify({ unit, vat }));
    } catch {
      // Not kept.
    }
  });

  const now = $derived(live.now);
  const nowS = $derived(Math.floor(now.getTime() / 1000));
  const lang = $derived(i18n.lang);
  const prices = $derived(live.snapshot?.prices);
  const entsoe = $derived(live.snapshot?.serverStatus?.entsoe?.state);
  const days = $derived(priceDays(points(history, PRICE_KEYS.dayAhead), now));
  const hasPrices = $derived(days.today.periods.length > 0 || days.tomorrow.periods.length > 0);
  const current = $derived(currentPeriod(days.today, now));
  const unitLabel = $derived(unit === 'cKwh' ? t('unitCKwh') : t('unitEurMwh'));
  const decimals = $derived(unit === 'cKwh' ? 2 : 1);
  const convert = (v: number) => convertPrice(v, unit, vat);
  const price = (v: number | null | undefined) => (v == null ? '–' : `${formatNumber(convert(v), lang, decimals)} ${unitLabel}`);

  const day = $derived(nowS - 24 * 3600);
  const fcrn = $derived.by((): ChartLine[] => {
    const up = between(points(history, PRICE_KEYS.fcrnUp), day, nowS);
    const down = between(points(history, PRICE_KEYS.fcrnDown), day, nowS);
    return [
      { key: 'up', label: t('fcrnUp'), color: UP, t: up.t, v: up.v.map(convert) },
      { key: 'down', label: t('fcrnDown'), color: DOWN, t: down.t, v: down.v.map(convert) },
    ];
  });

  const capFrom = $derived(nowS - 6 * 3600);
  const capTo = $derived(nowS + 24 * 3600);
  const capacity = $derived(
    CAPACITY_BORDERS.map((code) => {
      const border = borders.find((b) => b.code === code)!;
      const exp = between(points(history, capKey(code, 'export')), capFrom, capTo);
      const imp = between(points(history, capKey(code, 'import')), capFrom, capTo);
      // Fingrid publishes some directions as negative numbers; the chart shows magnitudes.
      const abs = (v: number[]) => v.map(Math.abs);
      const at = (p: typeof exp) => {
        const v = valueAt(p, nowS, 15 * 60);
        return v == null ? null : Math.abs(v);
      };
      return {
        border,
        exportNow: at(exp),
        importNow: at(imp),
        lines: [
          { key: 'export', label: t('capExport'), color: border.color, t: exp.t, v: abs(exp.v) },
          { key: 'import', label: t('capImport'), color: border.color + '99', t: imp.t, v: abs(imp.v), dashed: true },
        ] as ChartLine[],
      };
    }),
  );
</script>

<DataHeader title={t('marketTitle')} />

<div class="grid">
  <Panel title={t('dayAheadTitle')} {now} wide note={t('priceSource')}>
    {#snippet controls()}
      <div class="toggles">
        <div class="seg" role="group" aria-label={t('dayAheadTitle')}>
          <button class:active={unit === 'cKwh'} aria-pressed={unit === 'cKwh'} onclick={() => (unit = 'cKwh')}>{t('unitCKwh')}</button>
          <button class:active={unit === 'eurMwh'} aria-pressed={unit === 'eurMwh'} onclick={() => (unit = 'eurMwh')}>{t('unitEurMwh')}</button>
        </div>
        <label class="vat small"><input type="checkbox" bind:checked={vat} /> {t('withVat')}</label>
      </div>
    {/snippet}
    {#if !hasPrices}
      <p class="missing">{entsoe === 'failing' ? t('dayAheadFailing') : t('dayAheadMissing')}</p>
    {:else}
      <div class="stats">
        <div><div class="muted small">{t('dayAheadNow')}</div><div class="big now">{price(current?.eurMwh ?? prices?.dayAheadEurMwh)}</div></div>
        <div><div class="muted small">{t('dayAheadLow')}</div><div class="big">{price(days.today.low)}</div></div>
        <div><div class="muted small">{t('dayAheadHigh')}</div><div class="big">{price(days.today.high)}</div></div>
        <div><div class="muted small">{t('dayAheadAverage')}</div><div class="big">{price(days.today.average)}</div></div>
      </div>
      <div class="days">
        <div>
          <h4>{t('dayAheadToday')}</h4>
          <PriceBars day={days.today} {now} {convert} unit={unitLabel} {decimals} />
        </div>
        <div>
          <h4>{t('dayAheadTomorrow')}</h4>
          {#if days.tomorrow.periods.length}
            <PriceBars day={days.tomorrow} {now} {convert} unit={unitLabel} {decimals} />
            <p class="muted small">
              {t('dayAheadLow')} {price(days.tomorrow.low)} · {t('dayAheadHigh')} {price(days.tomorrow.high)} · {t('dayAheadAverage')} {price(days.tomorrow.average)}
            </p>
          {:else}
            <p class="muted">{t('tomorrowPending')}</p>
          {/if}
        </div>
      </div>
    {/if}
  </Panel>

  <Panel
    title={t('fcrnTitle')}
    {now}
    time={parseTime(prices?.imbalance421?.t)}
    values={[
      { label: t('fcrnUp'), color: UP, text: price(prices?.imbalance421?.eurMwh) },
      { label: t('fcrnDown'), color: DOWN, text: price(prices?.imbalance420?.eurMwh) },
    ]}
    note={t('fcrnNote')}
  >
    <TimeChart
      lines={fcrn}
      from={day}
      to={nowS}
      unit={unitLabel}
      format={(v, l) => formatNumber(v, l as 'fi', unit === 'cKwh' ? 1 : 0)}
      stepped
      zeroLine
      height={220}
    />
  </Panel>

  <Panel title={t('capacityTitle')} {now} note={t('capacityNote')}>
    {#each capacity as c (c.border.code)}
      <div class="cap">
        <div class="cap-head">
          <span class="dot" style:background={c.border.color}></span>
          <b>{borderName(c.border)}</b>
          <span class="muted small">
            {t('capExport')} {c.exportNow == null ? '–' : t('mw', formatMw(c.exportNow, lang))} · {t('capImport')}
            {c.importNow == null ? '–' : t('mw', formatMw(c.importNow, lang))}
          </span>
        </div>
        <TimeChart lines={c.lines} from={capFrom} to={capTo} nowLine={nowS} yMin={0} minRange={100} stepped legend={false} height={140} />
      </div>
    {/each}
  </Panel>
</div>

<style>
  .grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; align-items: start; }
  .toggles { display: flex; gap: 12px; align-items: center; flex-wrap: wrap; }
  .seg { display: inline-flex; border: 1px solid var(--outline); border-radius: 999px; overflow: hidden; }
  .seg button { background: none; border: none; padding: 4px 12px; cursor: pointer; }
  .seg button.active { background: var(--primary); color: var(--on-primary); }
  .vat { display: inline-flex; gap: 6px; align-items: center; cursor: pointer; }
  .missing { margin: 8px 0 0; padding: 10px 12px; border-radius: 8px; background: color-mix(in srgb, #f9a825 18%, transparent); }
  .stats { display: flex; gap: 24px; flex-wrap: wrap; margin: 8px 0 12px; }
  .big { font-size: 1.4rem; font-weight: 700; font-variant-numeric: tabular-nums; }
  .big.now { color: #e08e00; }
  .days { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
  h4 { font-size: 0.9rem; margin: 0 0 4px; }
  .cap + .cap { margin-top: 14px; }
  .cap-head { display: flex; align-items: baseline; gap: 8px; flex-wrap: wrap; margin-bottom: 2px; }
  .dot { width: 10px; height: 10px; border-radius: 50%; display: inline-block; }
  @media (max-width: 800px) {
    .grid, .days { grid-template-columns: minmax(0, 1fr); }
  }
</style>
