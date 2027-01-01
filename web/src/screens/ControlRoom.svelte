<script lang="ts">
  import { DEMO, fetchEvents, fetchHistory, TRANSFER_KEYS } from '../lib/api';
  import { i18n, localName, setLang, t, type Key } from '../lib/i18n.svelte';
  import { formatChange, formatMw, formatNumber, formatPercent, formatTime } from '../lib/format';
  import { live } from '../lib/live.svelte';
  import { convertPrice, currentPeriod, loadPriceSettings, priceDays } from '../lib/market';
  import type { FrequencyEvent, History } from '../lib/model';
  import { pollWhileVisible } from '../lib/poll';
  import { CONSUMPTION_KEY, FORECAST_KEYS, PRICE_KEYS, PRODUCTION_KEY, REGULATION_KEYS, SERIES, productionTypes } from '../lib/registry';
  import { consumptionVsForecast, productionSummary, reactorRows, reactors, windVsForecast } from '../lib/production';
  import { outageAlerts, outageLevel, outageName, reactorOutages, typeOutages } from '../lib/outages';
  import { recentEvents } from '../lib/events';
  import { points } from '../lib/series';
  import { statusSummary } from '../lib/status';
  import { frequencyLevel, inertiaLevel, reading } from '../lib/system';
  import { borderStates, netPosition, parseTime } from '../lib/transfers';
  import { MAP_H, MAP_W } from '../lib/map';
  import { WALL_MIN_WIDTH, fitBox, loadWallTheme, saveWallTheme, wallFontPx, type WallTheme } from '../lib/control';
  import { COLORS, productionChart, wallCharts, type Span, type WallChartId } from '../lib/wallCharts';
  import ChartDialog from '../components/ChartDialog.svelte';
  import ChartTitle from '../components/ChartTitle.svelte';
  import PriceBars from '../components/PriceBars.svelte';
  import TimeChart from '../components/TimeChart.svelte';
  import TransferMap from '../components/TransferMap.svelte';
  import WallTile from '../components/WallTile.svelte';
  import Credits from '../components/Credits.svelte';
  import EventsDialog from '../components/EventsDialog.svelte';
  import OutagesDialog from '../components/OutagesDialog.svelte';

  const KEYS = [
    CONSUMPTION_KEY,
    PRODUCTION_KEY,
    FORECAST_KEYS.consumption,
    FORECAST_KEYS.wind,
    SERIES.frequency.key,
    SERIES.kinetic.key,
    PRICE_KEYS.dayAhead,
    SERIES.boilers.key,
    SERIES.charging.key,
    SERIES.discharging.key,
    ...TRANSFER_KEYS,
    ...Object.values(REGULATION_KEYS),
    PRICE_KEYS.fcrnUp,
    PRICE_KEYS.fcrnDown,
    ...reactors.map((r) => r.series),
    ...productionTypes.map((p) => p.series),
  ];

  // One history load for every panel, every 3 minutes like the other views.
  let history = $state<History | null>(null);
  async function load() {
    try {
      history = await fetchHistory(KEYS, '24h', 'control');
    } catch {
      // Panels keep what they have; the top bar shows a dead server.
    }
  }
  $effect(() => pollWhileVisible(load, 3 * 60_000));

  // Frequency deviations; null until loaded, or for a server without the log.
  let events = $state.raw<FrequencyEvent[] | null>(null);
  let eventsOpen = $state(false);
  async function loadEvents() {
    try {
      events = (await fetchEvents()).events;
    } catch {
      // The frequency tile keeps the last count.
    }
  }
  $effect(() => pollWhileVisible(loadEvents, 3 * 60_000));

  // Screen size: the page is laid out for 1920 × 1080 and scaled with the root font size.
  let vw = $state(window.innerWidth);
  let vh = $state(window.innerHeight);
  const fontPx = $derived(wallFontPx(vw, vh));
  const fit = $derived(vw >= WALL_MIN_WIDTH);
  $effect(() => {
    const onResize = () => {
      vw = window.innerWidth;
      vh = window.innerHeight;
    };
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  });
  $effect(() => {
    const root = document.documentElement;
    root.style.fontSize = `${fontPx}px`;
    root.classList.toggle('wall-fit', fit);
    return () => {
      root.style.fontSize = '';
      root.classList.remove('wall-fit');
    };
  });

  // Dark by default; the choice is kept.
  let theme = $state<WallTheme>(loadWallTheme());
  $effect(() => {
    document.documentElement.dataset.theme = theme;
    saveWallTheme(theme);
    return () => delete document.documentElement.dataset.theme;
  });

  // A clock that ticks every second, and the screen kept awake where the browser allows it.
  let clock = $state(new Date());
  $effect(() => {
    const id = setInterval(() => (clock = new Date()), 1000);
    return () => clearInterval(id);
  });
  $effect(() => {
    let lock: WakeLockSentinel | null = null;
    let gone = false;
    const request = async () => {
      if (document.visibilityState !== 'visible' || !('wakeLock' in navigator)) return;
      try {
        const l = await navigator.wakeLock.request('screen');
        if (gone) void l.release();
        else lock = l;
      } catch {
        // Not allowed (battery saver, iframe): the screen may sleep.
      }
    };
    void request();
    document.addEventListener('visibilitychange', request);
    return () => {
      gone = true;
      document.removeEventListener('visibilitychange', request);
      void lock?.release();
    };
  });

  // The buttons and the pointer fade out when the mouse has not moved for a while.
  let idle = $state(false);
  $effect(() => {
    let timer: ReturnType<typeof setTimeout>;
    const wake = () => {
      idle = false;
      clearTimeout(timer);
      timer = setTimeout(() => (idle = true), 4000);
    };
    wake();
    window.addEventListener('pointermove', wake);
    window.addEventListener('keydown', wake);
    return () => {
      clearTimeout(timer);
      window.removeEventListener('pointermove', wake);
      window.removeEventListener('keydown', wake);
    };
  });

  let fullscreen = $state(!!document.fullscreenElement);
  $effect(() => {
    const onChange = () => (fullscreen = !!document.fullscreenElement);
    document.addEventListener('fullscreenchange', onChange);
    return () => document.removeEventListener('fullscreenchange', onChange);
  });
  function toggleFullscreen() {
    if (document.fullscreenElement) void document.exitFullscreen();
    else void document.documentElement.requestFullscreen?.().catch(() => {});
  }

  const lang = $derived(i18n.lang);
  const now = $derived(live.now);
  const nowS = $derived(Math.floor(now.getTime() / 1000));
  const day = $derived(nowS - 24 * 3600);
  const sixHours = $derived(nowS - 6 * 3600);
  const ahead = $derived(nowS + 8 * 3600);

  const status = $derived(statusSummary(live.snapshot, history, now));
  const production = $derived(productionSummary(live.snapshot, history, now));
  const reactorList = $derived(reactorRows(live.snapshot, null, now));
  const reactorOut = $derived(reactorOutages(live.snapshot));
  let outagesOpen = $state(false);
  // The production type the outage window is filtered to; null for every outage.
  let outagesType = $state<string | null>(null);
  function openOutages(type: string | null = null) {
    outagesType = type;
    outagesOpen = true;
  }
  const outageSummary = $derived(live.snapshot?.outages);
  // The unplanned outage named in the outage line: the first alerting one (red before yellow), else the biggest.
  const worstUnplanned = $derived(
    outageAlerts(live.snapshot)[0] ??
      (outageSummary?.active ?? []).filter((o) => o.planned === false).sort((a, b) => (b.unavailableMw ?? 0) - (a.unavailableMw ?? 0))[0],
  );
  const states = $derived(borderStates(live.snapshot, now));
  const net = $derived(netPosition(states, live.snapshot?.consumptionMw));
  const eventCount = $derived(events ? recentEvents(events, now).length : null);
  const freq = $derived(reading(live.snapshot, SERIES.frequency, now));
  const kinetic = $derived(reading(live.snapshot, SERIES.kinetic, now));
  const co2 = $derived(reading(live.snapshot, SERIES.co2Consumed, now));
  const wind = $derived(live.snapshot?.production?.wind?.mw ?? null);
  const windDiff = $derived(windVsForecast(live.snapshot, history, now));
  const consumptionDiff = $derived(consumptionVsForecast(live.snapshot, history, now));
  // As with frequency, only a fresh value alerts.
  const inertiaAlert = $derived.by(() => {
    const level = kinetic.stale ? null : inertiaLevel(kinetic.value);
    return level === 'veryLow' ? 'red' : level === 'low' ? 'yellow' : null;
  });
  // Only a fresh value alerts; an old one is greyed out instead.
  const freqAlert = $derived.by(() => {
    const level = freq.stale ? null : frequencyLevel(freq.value);
    return level === 'low' || level === 'high' ? level : null;
  });
  const dataTime = $derived(parseTime(live.snapshot?.time));

  const gridStates: Record<string, { label: Key; color: string }> = {
    normal: { label: 'gridNormal', color: '#2E7D32' },
    endangered: { label: 'gridEndangered', color: '#F9A825' },
    disturbance: { label: 'gridDisturbance', color: '#EF6C00' },
    blackout: { label: 'gridBlackout', color: '#C62828' },
    restoring: { label: 'gridRestoring', color: '#1565C0' },
  };
  const grid = $derived(gridStates[status.gridState ?? ''] ?? { label: 'gridUnknown' as Key, color: '#757575' });

  // Prices in the unit chosen on the Market view (c/kWh with VAT unless changed there).
  const priceSettings = loadPriceSettings();
  const priceUnit = $derived(priceSettings.unit === 'cKwh' ? t('unitCKwh') : t('unitEurMwh'));
  const priceDecimals = priceSettings.unit === 'cKwh' ? 2 : 1;
  const convert = (v: number) => convertPrice(v, priceSettings.unit, priceSettings.vat);
  const days = $derived(priceDays(points(history, PRICE_KEYS.dayAhead), now));
  const currentPrice = $derived(currentPeriod(days.today, now)?.eurMwh ?? live.snapshot?.prices?.dayAheadEurMwh ?? null);
  // Today and tomorrow share one y scale so their bars compare.
  const priceMax = $derived(Math.max(0, ...[...days.today.periods, ...days.tomorrow.periods].map((p) => convert(p.eurMwh))));
  const price = (v: number | null | undefined) => (v == null ? '–' : formatNumber(convert(v), lang, priceDecimals));

  const mw = (v: number | null | undefined) => (v == null ? '–' : formatMw(v, lang));

  // Every chart, for its tile here and for the window that enlarges it.
  const charts = $derived(
    wallCharts({ convert, unit: priceUnit, decimals: priceDecimals, axisDecimals: priceSettings.unit === 'cKwh' ? 1 : 0 }),
  );
  let openChart = $state<WallChartId | null>(null);
  const opener = (id: WallChartId) => () => (openChart = id);
  /** The production type whose chart is open, by key. */
  let openType = $state<string | null>(null);
  const openTypeChart = $derived.by(() => {
    const type = productionTypes.find((p) => p.key === openType);
    return type ? (type.key === 'wind' ? charts.wind : productionChart(type)) : null;
  });
  const dialogChart = $derived(openChart ? charts[openChart] : openTypeChart);
  const dialogOutages = $derived(openType ? typeOutages(live.snapshot, openType) : null);
  const closeChart = () => {
    openChart = null;
    openType = null;
  };
  const span = $derived<Span>({ from: day, now: nowS, to: ahead, forecastFrom: nowS - 3600 });
  const lines = (id: WallChartId, s = span) => charts[id].lines(history, s);

  const kpis = $derived([
    { label: t('consumption'), value: mw(status.consumption.mw), unit: 'MW', stale: status.consumption.stale, sub: status.consumption.changeMw },
    { label: t('production'), value: mw(status.production.mw), unit: 'MW', stale: status.production.stale, sub: status.production.changeMw },
    {
      label: (status.netImport.mw ?? 0) < 0 ? t('netExport') : t('netImport'),
      value: mw(status.netImport.mw == null ? null : Math.abs(status.netImport.mw)),
      unit: 'MW',
      stale: status.netImport.stale,
      sub: status.netImport.changeMw == null ? null : (status.netImport.mw ?? 0) < 0 ? -status.netImport.changeMw : status.netImport.changeMw,
    },
    {
      label: t('fossilFree'),
      value: production.fossilFreePct == null ? '–' : formatPercent(production.fossilFreePct, lang),
      unit: '%',
      stale: production.rows.some((r) => r.stale && (r.mw ?? 0) > 0),
      sub: null,
    },
    { label: t('controlCo2'), value: co2.value == null ? '–' : formatNumber(co2.value, lang, 0), unit: t('co2Unit'), stale: co2.stale, sub: null },
    {
      label: t('controlPriceNow'),
      value: price(currentPrice),
      unit: priceUnit,
      stale: false,
      sub: null,
    },
  ]);

  // mFRR activations and FCR-N balancing energy prices, as on the System and Market views.
  const regUp = $derived(reading(live.snapshot, SERIES.regulationUp, now));
  const regDown = $derived(reading(live.snapshot, { ...SERIES.regulationUp, field: 'regulationDownMw' }, now));
  const boilers = $derived(reading(live.snapshot, SERIES.boilers, now));
  const charging = $derived(reading(live.snapshot, SERIES.charging, now));
  const discharging = $derived(reading(live.snapshot, SERIES.discharging, now));
  const flowLines = $derived(lines('transfers'));
  // Only the reactors listed above the chart.
  const reactorLines = $derived(lines('reactors').filter((l) => reactorList.some((r) => r.reactor.series === l.key)));
  // An alerting tile has a solid background, so its line is recoloured to stand out.
  const recolour = (id: WallChartId, color: string | null, s = span) => lines(id, s).map((l) => ({ ...l, color: color ?? l.color }));
  const axisPx = $derived(Math.round(fontPx * 0.75));
  const maxShare = $derived(Math.max(1, ...production.rows.map((r) => r.sharePct ?? 0)));
  const hhmmss = $derived(
    clock.toLocaleTimeString(lang === 'fi' ? 'fi-FI' : 'en-GB', { timeZone: 'Europe/Helsinki', hour: '2-digit', minute: '2-digit', second: '2-digit' }),
  );
  const date = $derived(
    clock.toLocaleDateString(lang === 'fi' ? 'fi-FI' : 'en-GB', { timeZone: 'Europe/Helsinki', weekday: 'short', day: 'numeric', month: 'numeric', year: 'numeric' }),
  );
</script>

<div class={['wall', { fit, idle }]}>
  <header class="topbar">
    <div class="brand">
      <img src="./favicon.svg" alt="" />
      <div>
        <h1>{t('appName')}</h1>
        <div class="muted">{t('controlRoom')}</div>
      </div>
    </div>

    <div class="state" style:background={status.gridStateStale ? '#757575' : grid.color}>
      {t('gridStateLabel', t(grid.label))}
    </div>

    {#if freqAlert}
      <div class="state wall-alert red" role="alert">
        {t(freqAlert === 'low' ? 'controlFrequencyLow' : 'controlFrequencyHigh', formatNumber(freq.value ?? 0, lang, 3))}
      </div>
    {/if}

    {#if inertiaAlert}
      <div class="state wall-alert {inertiaAlert}" role="alert">
        {t(inertiaAlert === 'red' ? 'controlInertiaVeryLow' : 'controlInertiaLow', formatNumber(kinetic.value ?? 0, lang, 0))}
      </div>
    {/if}

    <div class="credits">
      <Credits link={false} />
    </div>

    <div class="notes">
      {#if live.maintenance}
        <span class="pill info">{t('controlMaintenance')}</span>
      {:else if live.error}
        <span class="pill alert">
          {live.fetchedAt ? t('controlOffline', formatTime(live.fetchedAt, lang, live.now)) : t('controlNoData')}
        </span>
      {:else if !live.snapshot}
        <span class="pill">{t('loading')}</span>
      {/if}
      {#if live.snapshot?.serverStatus?.fingrid?.state === 'degraded' || live.snapshot?.serverStatus?.fingrid?.state === 'paused'}
        <span class="pill warn">{live.snapshot.serverStatus.fingrid.state === 'paused' ? t('feedPaused') : t('feedDegraded')}</span>
      {/if}
      {#if DEMO}<span class="pill warn">{t('demoData')}</span>{/if}
    </div>

    <div class="controls">
      <button onclick={() => setLang(lang === 'fi' ? 'en' : 'fi')}>{lang === 'fi' ? 'EN' : 'FI'}</button>
      <button onclick={() => (theme = theme === 'dark' ? 'light' : 'dark')}>
        {theme === 'dark' ? t('controlThemeLight') : t('controlThemeDark')}
      </button>
      {#if document.fullscreenEnabled}
        <button onclick={toggleFullscreen} aria-pressed={fullscreen}>{t('controlFullscreen')}</button>
      {/if}
      <a href="#/status">{t('controlExit')}</a>
    </div>

    <div class="clock">
      <div class="time">{hhmmss}</div>
      <div class="muted">
        {date}{#if dataTime} · {t('dataTime', formatTime(dataTime, lang, live.now))}{/if}
      </div>
    </div>
  </header>

  <div class="grid">
    <!-- Column 1: headline numbers, production by type, reactors -->
    <div class="col">
      <section class="kpis">
        {#each kpis as k (k.label)}
          <div class="kpi">
            <div class="kpi-label">{k.label}</div>
            <div class={['kpi-value', { stale: k.stale }]}>{k.value}<span class="unit">{k.unit}</span></div>
            {#if k.sub != null}
              <div class="kpi-sub muted">{t('changePerPeriod', formatChange(k.sub, lang))}</div>
            {/if}
          </div>
        {/each}
      </section>

      <section class="panel types">
        <h3>{t('productionByType')}</h3>
        <div class="type-rows">
        {#each production.rows as r (r.type.key)}
          {const out = $derived(typeOutages(live.snapshot, r.type.key))}
          <div class={['type', { none: r.mw == null || r.mw < 0.5 }]}>
            <span class="swatch" style:background={r.type.color}></span>
            <span class="name">
              <button class="type-open" aria-haspopup="dialog" title={t('chartOpen')} onclick={() => (openType = r.type.key)}>{localName(r.type)}</button>
              {#if out.count > 0}<button class={['type-outage', { red: out.red }]} aria-haspopup="dialog" aria-label="{localName(r.type)}: {t('controlOutagesOpen')}" title={t('controlOutagesOpen')} onclick={() => openOutages(r.type.key)}>›</button>{/if}
            </span>
            <span class={['mw', { stale: r.stale }]}>{r.mw == null ? '–' : formatMw(r.mw, lang)}</span>
            <span class="share muted">{r.sharePct == null ? '' : `${formatPercent(r.sharePct, lang)} %`}</span>
            <span class="bar"><i style:width="{((r.sharePct ?? 0) / maxShare) * 100}%" style:background={r.type.color}></i></span>
          </div>
        {/each}
        </div>
        {#if outageSummary}
          <!-- Also shown when nothing is out, since the window lists coming outages too. -->
          <button
            class={['outage-line', { red: worstUnplanned != null && outageLevel(worstUnplanned) === 'red', none: !outageSummary.count }]}
            aria-haspopup="dialog"
            title={t('controlOutagesOpen')}
            onclick={() => openOutages()}
          >
            <span>{t('controlOutages')}: {formatMw(outageSummary.unavailableMw ?? 0, lang)} MW <i aria-hidden="true">›</i></span>
            {#if worstUnplanned}
              <span>{t('outageUnplanned')}: {worstUnplanned.unit ?? outageName(worstUnplanned)}, {formatMw(worstUnplanned.unavailableMw ?? 0, lang)} MW</span>
            {/if}
          </button>
        {/if}
      </section>

      {#if reactorList.length > 0}
        <WallTile title={t('controlReactors')} onopen={opener('reactors')}>
          {#snippet children(_w, h)}
            <div class="reactor-grid">
              {#each reactorList as r (r.reactor.code)}
                <div class="reactor">
                  <span class="swatch" style:background={r.reactor.color}></span>
                  <span class="name">{localName(r.reactor)}</span>
                  {#if reactorOut.get(r.reactor.code)?.end}
                    {const o = $derived(reactorOut.get(r.reactor.code))}
                    <button class={['reactor-outage', { red: o?.planned === false }]} aria-haspopup="dialog" title={t('controlOutagesOpen')} onclick={() => openOutages()}>{t(o && o.unavailableMw != null && o.installedMw != null && o.unavailableMw < o.installedMw - 0.5 ? 'reactorLimit' : 'reactorOutage', formatTime(new Date(o?.end ?? ''), lang, now))}</button>
                  {/if}
                  <span class={['mw', { stale: r.stale }]}>{r.mw == null ? '–' : formatMw(r.mw, lang)}</span>
                </div>
              {/each}
            </div>
            <TimeChart
              {...charts.reactors.style}
              lines={reactorLines}
              from={day}
              to={nowS}
              legend={false}
              height={h - fontPx * 0.9 * 1.35 * reactorList.length - 8}
              fontPx={axisPx}
            />
          {/snippet}
        </WallTile>
      {/if}
    </div>

    <!-- Column 2: the transfer map -->
    <div class="col">
      <!-- The map is drawn 23 rem wide and its column fits it (see .grid). -->
      <!-- The map sits at the left; net position and the two balancing charts fill the space beside it. -->
      <WallTile title={t('transfersTitle')} bodyHeight="36.6rem">
        {#snippet children(w, h)}
          {const box = $derived(fitBox(w, h, MAP_W / MAP_H))}
          {const sideH = $derived(Math.max(60, (h - fontPx * 10.6) / 2))}
          <div class="map-row">
            <div class="map" style:width="{box.width}px">
              <TransferMap {states} />
            </div>
            <div class="side">
              {#if net}
                <div class="net">
                  <div class="hl-label muted">{net.mw >= 0.5 ? t('netExport') : net.mw <= -0.5 ? t('netImport') : t('netBalanced')}</div>
                  <div class={['hl', { stale: net.stale }]}>{t('mw', formatMw(Math.abs(net.mw), lang))}</div>
                </div>
              {/if}
              <div class="mini">
                <div class="mini-head">
                  <div class="muted"><ChartTitle title={t('controlRegulation')} onopen={opener('regulation')} /></div>
                  <div>
                    <b class={{ stale: regUp.stale }} style:color={COLORS.up}>{mw(regUp.value)}</b>
                    <b class={{ stale: regDown.stale }} style:color={COLORS.down}>{mw(regDown.value)}</b>
                  </div>
                </div>
                <div class="opens" role="presentation" onclick={opener('regulation')}>
                  <TimeChart {...charts.regulation.style} lines={lines('regulation')} from={day} to={nowS} legend={false} height={sideH} fontPx={axisPx} />
                </div>
              </div>
              <div class="mini">
                <div class="mini-head">
                  <div class="muted"><ChartTitle title={t('controlFcrnPrice')} onopen={opener('fcrn')} /></div>
                  <div>
                    <b style:color={COLORS.up}>{price(live.snapshot?.prices?.imbalance421?.eurMwh)}</b>
                    <b style:color={COLORS.down}>{price(live.snapshot?.prices?.imbalance420?.eurMwh)}</b>
                  </div>
                </div>
                <div class="opens" role="presentation" onclick={opener('fcrn')}>
                  <TimeChart {...charts.fcrn.style} lines={lines('fcrn')} from={day} to={nowS} legend={false} height={sideH} fontPx={axisPx} />
                </div>
              </div>
              <div class="mini-legend muted">
                <span><i style:background={COLORS.up}></i>{t('regulationUp')}</span>
                <span><i style:background={COLORS.down}></i>{t('regulationDown')}</span>
              </div>
            </div>
          </div>
        {/snippet}
      </WallTile>
      <WallTile title={t('controlTransfers')} onopen={opener('transfers')} legend={flowLines.map((l) => ({ label: l.label, color: l.color }))}>
        {#snippet children(_w, h)}
          <TimeChart {...charts.transfers.style} lines={flowLines} from={day} to={nowS} legend={false} height={h} fontPx={axisPx} />
        {/snippet}
      </WallTile>
    </div>

    <!-- Column 3: consumption, production mix, wind -->
    <div class="col">
      <WallTile
        title={t('controlConsProd')}
        onopen={opener('consProd')}
        legend={[
          { label: t('consumption'), color: COLORS.consumption },
          { label: t('production'), color: COLORS.production },
          { label: t('forecast'), color: COLORS.consumption, dashed: true },
        ]}
      >
        <!-- In the headline, since three legend entries leave no room beside them, and in the consumption line's colour. -->
        {#snippet headline()}
          {#if consumptionDiff != null}<span class="hl-note" style:color={COLORS.consumption} title={t('consumption')}>{t('controlVsForecast', formatChange(consumptionDiff, lang))}</span>{/if}
        {/snippet}
        {#snippet children(_w, h)}
          <TimeChart {...charts.consProd.style} lines={lines('consProd')} from={day} to={ahead} nowLine={nowS} legend={false} height={h} fontPx={axisPx} />
        {/snippet}
      </WallTile>
      <WallTile
        title={t('controlWind')}
        onopen={opener('wind')}
        legend={[
          { label: t('measured'), color: COLORS.wind },
          { label: t('forecast'), color: COLORS.wind, dashed: true },
        ]}
      >
        {#snippet headline()}
          {#if wind != null}
            {#if production.windOfCapacityPct != null}
              <span class="hl-label muted">{t('controlOfCapacity', formatPercent(production.windOfCapacityPct, lang))}</span>
            {/if}
            <span class="hl">{t('mw', formatMw(wind, lang))}</span>
          {/if}
        {/snippet}
        {#snippet legendNote()}
          {#if windDiff != null}{t('controlVsForecast', formatChange(windDiff, lang))}{/if}
        {/snippet}
        {#snippet children(_w, h)}
          <TimeChart {...charts.wind.style} lines={lines('wind')} from={day} to={ahead} nowLine={nowS} legend={false} height={h} fontPx={axisPx} />
        {/snippet}
      </WallTile>
      <WallTile
        title={t('controlBoilersBatteries')}
        legend={[
          { label: t('electricBoilers'), color: COLORS.boilers },
          { label: t('batteryCharging'), color: COLORS.charging },
          { label: t('batteryDischarging'), color: COLORS.discharging },
        ]}
      >
        {#snippet children(_w, h)}
          {const ch = $derived(h - fontPx * 1.5)}
          <div class="days both">
            <div>
              <div class="half-head">
                <span class="muted"><ChartTitle title={t('electricBoilers')} onopen={opener('boilers')} /></span>
                <b class={{ stale: boilers.stale }} style:color={COLORS.boilers}>{t('mw', mw(boilers.value))}</b>
              </div>
              <div class="opens" role="presentation" onclick={opener('boilers')}>
                <TimeChart {...charts.boilers.style} lines={lines('boilers')} from={day} to={nowS} legend={false} height={ch} fontPx={axisPx} />
              </div>
            </div>
            <div>
              <div class="half-head">
                <span class="muted"><ChartTitle title={t('batteries')} onopen={opener('batteries')} /></span>
                <span>
                  <b class={{ stale: charging.stale }} style:color={COLORS.charging} title={t('batteryCharging')}>{mw(charging.value)}</b>
                  <b class={{ stale: discharging.stale }} style:color={COLORS.discharging} title={t('batteryDischarging')}>{mw(discharging.value)}</b>
                  <span class="muted">MW</span>
                </span>
              </div>
              <div class="opens" role="presentation" onclick={opener('batteries')}>
                <TimeChart {...charts.batteries.style} lines={lines('batteries')} from={day} to={nowS} legend={false} height={ch} fontPx={axisPx} />
              </div>
            </div>
          </div>
        {/snippet}
      </WallTile>
    </div>

    <!-- Column 4: frequency, inertia, prices -->
    <div class="col">
      <WallTile title={t('controlFrequency')} onopen={opener('frequency')} alert={freqAlert ? 'red' : null}>
        {#snippet headline()}
          {#if eventCount != null}
            <button class="events-link" aria-haspopup="dialog" title={t('eventsOpen')} onclick={() => (eventsOpen = true)}>{eventCount === 1 ? t('eventsCountOne') : t('eventsCount', eventCount)} ›</button>
          {/if}
          <span class={['hl', { stale: freq.stale }]}>
            {freq.value == null ? '–' : `${formatNumber(freq.value, lang, 3)} Hz`}
          </span>
        {/snippet}
        {#snippet children(_w, h)}
          <TimeChart
            {...charts.frequency.style}
            lines={recolour('frequency', freqAlert ? '#FFFFFF' : null, { ...span, from: sixHours })}
            from={sixHours}
            to={nowS}
            legend={false}
            height={h}
            fontPx={axisPx}
          />
        {/snippet}
      </WallTile>
      <WallTile title={t('controlInertia')} onopen={opener('inertia')} alert={inertiaAlert}>
        {#snippet headline()}
          {#if inertiaAlert}
            <span class="hl-label">{inertiaAlert === 'red' ? t('inertiaVeryLow') : t('inertiaLow')}</span>
          {/if}
          <span class={['hl', { stale: kinetic.stale }]}>
            {kinetic.value == null ? '–' : `${formatNumber(kinetic.value, lang, 0)} GWs`}
          </span>
        {/snippet}
        {#snippet children(_w, h)}
          <TimeChart
            {...charts.inertia.style}
            lines={recolour('inertia', inertiaAlert === 'red' ? '#FFFFFF' : inertiaAlert === 'yellow' ? '#1A1C1E' : null)}
            from={day}
            to={nowS}
            legend={false}
            height={h}
            fontPx={axisPx}
          />
        {/snippet}
      </WallTile>
      <WallTile title={t('dayAheadTitle')} onopen={opener('dayAhead')}>
        {#snippet headline()}
          {#if days.today.periods.length}
            <span class="hl-label muted">
              {t('dayAheadLow')} {price(days.today.low)} · {t('dayAheadHigh')} {price(days.today.high)}
            </span>
            <span class="hl now">{price(currentPrice)} {priceUnit}</span>
          {/if}
        {/snippet}
        {#snippet children(w, h)}
          {#if days.today.periods.length || days.tomorrow.periods.length}
            {const both = $derived(days.tomorrow.periods.length > 0)}
            <div class={['days', { both }]}>
              <div>
                <div class="day-label muted">{t('dayAheadToday')}</div>
                <PriceBars day={days.today} {now} {convert} unit={priceUnit} decimals={priceDecimals} height={h - fontPx * 1.4} fontPx={axisPx} readout={false} scaleMax={priceMax} />
              </div>
              {#if both}
                <div>
                  <div class="day-label muted">
                    {t('dayAheadTomorrow')} · {t('dayAheadAverage')} {price(days.tomorrow.average)}
                  </div>
                  <PriceBars day={days.tomorrow} {now} {convert} unit={priceUnit} decimals={priceDecimals} height={h - fontPx * 1.4} fontPx={axisPx} readout={false} scaleMax={priceMax} />
                </div>
              {/if}
            </div>
          {:else}
            <p class="muted" style:max-width="{w}px">{t('controlNoPrices')}</p>
          {/if}
        {/snippet}
      </WallTile>
    </div>
  </div>
</div>

{#if dialogChart}
  <ChartDialog
    chart={dialogChart}
    initial={history}
    height={Math.max(220, vh - fontPx * 14)}
    fontPx={Math.round(fontPx * 0.9)}
    outages={dialogOutages?.count
      ? {
          red: dialogOutages.red,
          open: () => {
            const type = openType;
            closeChart();
            openOutages(type);
          },
        }
      : undefined}
    onclose={closeChart}
  />
{/if}

{#if eventsOpen && events}
  <EventsDialog {events} onclose={() => (eventsOpen = false)} />
{/if}

{#if outagesOpen}
  <OutagesDialog type={outagesType} onclose={() => (outagesOpen = false)} />
{/if}

<style>
  :global(html.wall-fit),
  :global(html.wall-fit body) {
    height: 100%;
    overflow: hidden;
  }
  .wall {
    display: flex;
    flex-direction: column;
    gap: 0.6rem;
    padding: 0.6rem 0.8rem 0.8rem;
    min-height: 100vh;
  }
  .wall.fit { height: 100vh; }
  .wall.idle { cursor: none; }

  .topbar { display: flex; align-items: center; gap: 1.2rem; min-height: 3.4rem; }
  .brand { display: flex; align-items: center; gap: 0.6rem; }
  .brand img { width: 2.4rem; height: 2.4rem; border-radius: 0.5rem; }
  h1 { font-size: 1.3rem; line-height: 1.1; }
  .brand .muted { font-size: 0.85rem; }
  .state {
    color: #fff;
    font-weight: 700;
    font-size: 1.15rem;
    padding: 0.45rem 1.1rem;
    border-radius: 999px;
    white-space: nowrap;
  }
  .wall-alert.red { background: #c62828; }
  .wall-alert.yellow { background: #fbc02d; color: #1a1c1e; }
  /* The bar has no room for an alert, the sources and a fault note or second alert; the sources give way. */
  .topbar:has(:global(.wall-alert)):has(:global(.pill)) .credits,
  .topbar:has(:global(.wall-alert + .wall-alert)) .credits { display: none; }
  /* Two alerts and a fault note: smaller alerts, and the name gives way too. */
  .topbar:has(:global(.wall-alert + .wall-alert)):has(:global(.pill)) .brand > div { display: none; }
  .topbar:has(:global(.wall-alert + .wall-alert)):has(:global(.pill)) .state { font-size: 1rem; padding-inline: 0.9rem; }
  .credits { font-size: 0.7rem; line-height: 1.3; color: var(--muted); max-width: 42rem; }
  .notes { flex: 1; display: flex; gap: 0.5rem; flex-wrap: wrap; min-width: 0; }
  .pill { padding: 0.3rem 0.8rem; border-radius: 999px; font-size: 0.85rem; background: color-mix(in srgb, var(--muted) 18%, transparent); }
  .pill.alert { background: #c62828; color: #fff; font-weight: 600; }
  .pill.warn { background: color-mix(in srgb, #f9a825 28%, transparent); }
  .pill.info { background: color-mix(in srgb, #1565c0 30%, transparent); }
  .controls { display: flex; gap: 0.4rem; transition: opacity 0.4s; }
  .idle .controls { opacity: 0; }
  .controls button,
  .controls a {
    background: none;
    border: 1px solid var(--outline);
    border-radius: 999px;
    padding: 0.3rem 0.8rem;
    font-size: 0.8rem;
    cursor: pointer;
    color: inherit;
    text-decoration: none;
    white-space: nowrap;
  }
  .controls button[aria-pressed='true'] { background: var(--primary); color: var(--on-primary); }
  .clock { text-align: right; }
  .clock .time { font-size: 2rem; font-weight: 700; font-variant-numeric: tabular-nums; line-height: 1; }
  .clock .muted { font-size: 0.8rem; margin-top: 0.2rem; white-space: nowrap; }

  .grid {
    flex: 1;
    min-height: 0;
    display: grid;
    /* Columns 3 and 4 with the gap between them take exactly the right half of the screen. */
    --half: calc(50vw - 0.8rem - 0.3rem);
    grid-template-columns: 19.5rem minmax(0, 1fr) calc((var(--half) - 0.6rem) / 2) calc((var(--half) - 0.6rem) / 2);
    gap: 0.6rem;
  }
  .col { display: flex; flex-direction: column; gap: 0.6rem; min-height: 0; min-width: 0; }

  .panel {
    background: var(--surface);
    border: 1px solid var(--outline);
    border-radius: 0.6rem;
    padding: 0.6rem 0.8rem;
    min-height: 0;
    overflow: hidden;
  }
  h3 { font-size: 0.95rem; font-weight: 600; color: var(--muted); margin-bottom: 0.4rem; }

  .kpis { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0.6rem; }
  .kpi {
    background: var(--surface);
    border: 1px solid var(--outline);
    border-radius: 0.6rem;
    padding: 0.55rem 0.8rem;
    min-width: 0;
  }
  .kpi-label { font-size: 0.8rem; color: var(--muted); font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .kpi-value { font-size: 1.65rem; font-weight: 700; font-variant-numeric: tabular-nums; line-height: 1.15; white-space: nowrap; }
  .unit { font-size: 0.75rem; font-weight: 600; color: var(--muted); margin-left: 0.3rem; }
  .kpi-sub { font-size: 0.75rem; font-variant-numeric: tabular-nums; }

  .types { flex: none; display: flex; flex-direction: column; }
  .outage-line,
  .reactor-outage { background: none; border: none; padding: 0; text-align: left; cursor: pointer; }
  /* The name's button covers the whole row, so a click anywhere on it opens the chart; the outage mark sits on top. */
  .type-open,
  .type-outage { background: none; border: none; padding: 0; text-align: left; line-height: inherit; cursor: pointer; }
  .type-open::after { content: ''; position: absolute; inset: 0; }
  .type-open { min-width: 0; }
  .type-open:hover { text-decoration: underline; }
  .type-outage { position: relative; z-index: 1; font-weight: 700; color: var(--warn); }
  /* A bigger target than the mark itself. */
  .type-outage::after { content: ''; position: absolute; inset: -0.1rem -0.3rem; }
  .type-outage.red { color: var(--import); }
  .idle .type-open,
  .idle .type-outage,
  .idle .outage-line,
  .idle .reactor-outage { cursor: none; }
  .outage-line:hover,
  .reactor-outage:hover { text-decoration: underline; }
  .outage-line { margin-top: 0.4rem; font-size: 0.85rem; font-weight: 600; color: var(--warn); }
  .outage-line.none { color: var(--muted); }
  .outage-line i { font-style: normal; }
  .outage-line > span { display: block; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .outage-line.red, .reactor-outage.red { color: var(--import); }
  .reactor-outage { font-size: 0.8rem; font-weight: 600; color: var(--warn); white-space: nowrap; }
  .type-rows { display: flex; flex-direction: column; gap: 0.3rem; }
  .type {
    position: relative;
    display: grid;
    grid-template-columns: 0.3rem minmax(0, 1fr) 3.6rem 2.9rem;
    grid-template-rows: auto 0.25rem;
    column-gap: 0.5rem;
    align-items: center;
    row-gap: 0.1rem;
    font-size: 0.95rem;
    line-height: 1.15;
    font-variant-numeric: tabular-nums;
  }
  .type.none { opacity: 0.55; }
  .type .swatch { grid-row: 1 / 3; align-self: stretch; border-radius: 2px; }
  .type .name { display: flex; align-items: flex-end; gap: 0.3rem; overflow-wrap: break-word; hyphens: auto; }
  .type .mw { text-align: right; font-weight: 700; align-self: end; }
  .type .share { text-align: right; font-size: 0.8rem; align-self: end; }
  .type .bar { grid-column: 2 / 5; grid-row: 2; height: 0.25rem; background: color-mix(in srgb, var(--muted) 12%, transparent); border-radius: 2px; overflow: hidden; }
  .type .bar i { display: block; height: 100%; border-radius: 2px; }

  .reactor-grid { height: auto; margin-bottom: 4px; display: grid; grid-template-columns: minmax(0, 1fr); gap: 0.1rem; }
  .reactor { display: flex; align-items: center; gap: 0.45rem; font-size: 0.9rem; line-height: 1.35; font-variant-numeric: tabular-nums; }
  .reactor .swatch { width: 0.55rem; height: 0.55rem; border-radius: 50%; flex: none; }
  .reactor .name { flex: 1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .reactor .mw { font-weight: 700; }

  .map-row { height: 100%; display: flex; gap: 0.6rem; }
  .map-row .map { flex: none; }
  .side { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 0.3rem; }
  .net { text-align: right; }
  .net .hl-label { margin-right: 0; }
  .mini-head { font-size: 0.75rem; line-height: 1.4; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-variant-numeric: tabular-nums; }
  .mini-head b + b { margin-left: 0.4rem; }
  .mini-legend { display: flex; flex-wrap: wrap; gap: 0.2rem 0.8rem; font-size: 0.7rem; }
  .mini-legend i { display: inline-block; width: 0.8rem; height: 0.18rem; margin-right: 0.3rem; vertical-align: middle; }
  .map { --chip-font: clamp(0.7rem, 2.9cqi, 1rem); }
  .hl { font-size: 1.5rem; font-weight: 700; color: var(--on-surface); }
  .hl-label { font-size: 0.8rem; margin-right: 0.5rem; font-weight: 600; }
  .events-link { background: none; border: none; padding: 0; margin-right: 0.6rem; font-size: 0.85rem; font-weight: 600; color: var(--muted); cursor: pointer; }
  .events-link:hover { text-decoration: underline; }
  .idle .events-link { cursor: none; }
  .hl-note { font-size: 0.95rem; font-weight: 600; }
  .hl.now { color: #e08e00; }
  .stale { color: var(--faint) !important; }
  .opens { cursor: pointer; }
  .idle .opens { cursor: none; }

  .days { display: grid; grid-template-columns: minmax(0, 1fr); gap: 0.8rem; height: 100%; }
  .days.both { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .half-head { display: flex; justify-content: space-between; align-items: baseline; gap: 0.5rem; font-size: 0.85rem; height: 1.5em; white-space: nowrap; overflow: hidden; font-variant-numeric: tabular-nums; }
  .half-head b + b { margin-left: 0.5rem; }
  .day-label { font-size: 0.75rem; height: 1.4em; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

  /* Narrow screens: the panels stack and the page scrolls. */
  .wall:not(.fit) .grid { grid-template-columns: minmax(0, 1fr); }
  .wall:not(.fit) .col { gap: 0.6rem; }
  .wall:not(.fit) :global(.tile) { flex: none; height: 18rem; }
  .wall:not(.fit) .col:nth-child(2) :global(.tile) { height: 32rem; }
  .wall:not(.fit) :global(.tile.fixed) { height: auto; }
  .wall:not(.fit) .topbar { flex-wrap: wrap; }
  .wall:not(.fit) .types { flex: none; }
  .wall:not(.fit) .type-rows { gap: 0.4rem; }
</style>
