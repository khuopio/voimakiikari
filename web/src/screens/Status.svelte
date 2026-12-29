<script lang="ts">
  import { fetchHistory } from '../lib/api';
  import { i18n, localName, t, type Key } from '../lib/i18n.svelte';
  import { formatChange, formatMw, formatPercent, formatTime } from '../lib/format';
  import { live } from '../lib/live.svelte';
  import type { History } from '../lib/model';
  import { pollWhileVisible } from '../lib/poll';
  import { CONSUMPTION_KEY, PRODUCTION_KEY, productionTypes } from '../lib/registry';
  import { between, points } from '../lib/series';
  import { MAINLAND_FLOW_KEYS, statusSummary, type Metric } from '../lib/status';
  import { productionSummary } from '../lib/production';
  import { alertLevel, outageAlerts, outageName } from '../lib/outages';
  import DataHeader from '../components/DataHeader.svelte';
  import TimeChart, { type ChartLine } from '../components/TimeChart.svelte';

  const CONSUMPTION_COLOR = '#E65100';
  const PRODUCTION_COLOR = '#1565C0';
  const NET_COLOR = '#6A1B9A';
  const KEYS = [CONSUMPTION_KEY, PRODUCTION_KEY, ...MAINLAND_FLOW_KEYS, ...productionTypes.map((p) => p.series)];

  let history = $state<History | null>(null);

  async function load() {
    try {
      history = await fetchHistory(KEYS, '24h', 'status');
    } catch {
      // Charts keep what they have.
    }
  }
  $effect(() => pollWhileVisible(load, 3 * 60_000));

  const summary = $derived(statusSummary(live.snapshot, history, live.now));
  const production = $derived(productionSummary(live.snapshot, history, live.now));
  const nowS = $derived(Math.floor(live.now.getTime() / 1000));
  const from = $derived(nowS - 6 * 3600);

  const gridStates: Record<string, { label: Key; color: string }> = {
    normal: { label: 'gridNormal', color: '#2E7D32' },
    endangered: { label: 'gridEndangered', color: '#F9A825' },
    disturbance: { label: 'gridDisturbance', color: '#EF6C00' },
    blackout: { label: 'gridBlackout', color: '#C62828' },
    restoring: { label: 'gridRestoring', color: '#1565C0' },
  };
  const grid = $derived(gridStates[summary.gridState ?? ''] ?? { label: 'gridUnknown' as Key, color: '#757575' });

  const net = $derived(summary.netImport);
  const metrics = $derived<{ label: string; metric: Metric; color: string }[]>([
    { label: t('consumption'), metric: summary.consumption, color: CONSUMPTION_COLOR },
    { label: t('production'), metric: summary.production, color: PRODUCTION_COLOR },
    {
      label: (net.mw ?? 0) < 0 ? t('netExport') : t('netImport'),
      metric: { ...net, mw: net.mw == null ? null : Math.abs(net.mw) },
      color: NET_COLOR,
    },
  ]);

  const line = (key: string, label: string, color: string): ChartLine => {
    const p = between(points(history, key), from, nowS);
    return { key, label, color, t: p.t, v: p.v };
  };
  const mainLines = $derived([
    line(CONSUMPTION_KEY, t('consumption'), CONSUMPTION_COLOR),
    line(PRODUCTION_KEY, t('production'), PRODUCTION_COLOR),
  ]);
  const typeLines = $derived(productionTypes.map((p) => line(p.series, localName(p), p.color)));
  const alerts = $derived(outageAlerts(live.snapshot));
  const level = $derived(alertLevel(alerts));
  const alertText = $derived.by(() => {
    if (alerts.length === 0) return null;
    if (alerts.length === 1) {
      const o = alerts[0];
      return t('outageAlert', outageName(o), formatMw(o.unavailableMw ?? 0, i18n.lang), o.start ? formatTime(new Date(o.start), i18n.lang, live.now) : '?');
    }
    return t('outageAlerts', formatMw(alerts.reduce((s, o) => s + (o.unavailableMw ?? 0), 0), i18n.lang));
  });
  const anyStale = $derived(metrics.some((m) => m.metric.stale) || production.rows.some((r) => r.stale));
</script>

<DataHeader title={t('statusTitle')} />

<div class="grid">
  <div class="col">
    <section class="banner" style:background={summary.gridStateStale ? '#757575' : grid.color}>
      <div class="banner-text">{t('gridStateLabel', t(grid.label))}</div>
      <details>
        <summary>{t('gridStateHelpTitle')}</summary>
        <p>{t('gridStateHelp')}</p>
      </details>
    </section>

    {#if alertText}
      <a class={['outage-alert', { yellow: level === 'yellow' }]} href="#/production">
        <span>{alertText}</span>
        <span class="small">{t('outageAlertMore')} →</span>
      </a>
    {/if}

    <section class="card metrics">
      {#each metrics as m (m.color)}
        <div class="metric">
          <span class="dot" style:background={m.color}></span>
          <span class="label">{m.label}</span>
          <span class="value-col">
            <span class={['value', { stale: m.metric.stale }]}>
              {m.metric.mw == null ? t('noData') : t('mw', formatMw(m.metric.mw, i18n.lang))}
            </span>
            {#if m.metric.changeMw != null}
              <span class="muted small">{t('changePerPeriod', formatChange(m.metric.changeMw, i18n.lang))}</span>
            {/if}
          </span>
        </div>
      {/each}
    </section>

    <section class="card">
      <h3>{t('productionByType')}</h3>
      {#each production.rows.filter((r) => r.mw != null) as r (r.type.key)}
        <div class="type">
          <span class="swatch" style:background={r.type.color}></span>
          <span class="label">{localName(r.type)}</span>
          <span class={{ stale: r.stale }}>{t('mw', formatMw(r.mw ?? 0, i18n.lang))}</span>
          <span class="share muted small">{r.sharePct == null ? '' : t('percent', formatPercent(r.sharePct, i18n.lang))}</span>
        </div>
      {/each}
      <a class="more" href="#/production">{t('showAllProduction')} →</a>
    </section>
    {#if anyStale}
      <p class="muted small">{t('staleHint')}</p>
    {/if}
  </div>

  <div class="col">
    <section class="card">
      <h3>{t('chartConsumptionProduction')}</h3>
      <TimeChart lines={mainLines} {from} to={nowS} />
    </section>
    <section class="card">
      <h3>{t('chartProductionByType')}</h3>
      <TimeChart lines={typeLines} {from} to={nowS} toggle />
    </section>
  </div>
</div>

<style>
  .grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1.3fr); gap: 16px; }
  .col { display: flex; flex-direction: column; gap: 12px; min-width: 0; }
  h3 { font-size: 1rem; margin-bottom: 8px; }
  .banner { color: #fff; border-radius: var(--radius); padding: 16px; }
  .banner-text { font-size: 1.15rem; font-weight: 600; }
  .banner details { margin-top: 6px; font-size: 0.85rem; }
  .banner summary { cursor: pointer; opacity: 0.9; }
  .banner p { margin: 6px 0 0; line-height: 1.4; }
  .outage-alert { display: flex; flex-direction: column; gap: 2px; background: #c62828; color: #fff; border-radius: var(--radius); padding: 12px 16px; text-decoration: none; font-weight: 600; }
  .outage-alert.yellow { background: #f9a825; color: #000; }
  .outage-alert .small { font-weight: 400; opacity: 0.9; }
  .metrics { padding: 4px 16px; }
  .metric { display: flex; align-items: center; gap: 10px; padding: 12px 0; }
  .metric + .metric { border-top: 1px solid var(--outline); }
  .dot { width: 10px; height: 10px; border-radius: 50%; flex: none; }
  .label { flex: 1; }
  .metric .label { font-size: 1.05rem; }
  .value-col { display: flex; flex-direction: column; align-items: flex-end; }
  .value { font-size: 1.4rem; font-weight: 700; font-variant-numeric: tabular-nums; }
  .stale { color: var(--faint); }
  .type { display: flex; align-items: center; gap: 8px; padding: 4px 0; font-variant-numeric: tabular-nums; }
  .swatch { width: 4px; height: 16px; border-radius: 2px; flex: none; }
  .share { width: 3.5em; text-align: right; }
  .more { display: block; text-align: right; margin-top: 8px; color: var(--primary); text-decoration: none; font-weight: 600; }
  @media (max-width: 800px) {
    .grid { grid-template-columns: minmax(0, 1fr); }
  }
</style>
