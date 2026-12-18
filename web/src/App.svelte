<script lang="ts">
  import { i18n, setLang, t, type Key } from './lib/i18n.svelte';
  import { DEMO } from './lib/api';
  import { startLive } from './lib/live.svelte';
  import Transfers from './screens/Transfers.svelte';
  import Status from './screens/Status.svelte';
  import Production from './screens/Production.svelte';
  import System from './screens/System.svelte';
  import Market from './screens/Market.svelte';
  import ControlRoom from './screens/ControlRoom.svelte';

  type Tab = 'transfers' | 'status' | 'production' | 'system' | 'market';
  /** The control room is a page of its own (#/control), not one of the tabs. */
  type Route = Tab | 'control';
  const tabs: { id: Tab; label: Key }[] = [
    { id: 'status', label: 'tabStatus' },
    { id: 'transfers', label: 'tabTransfers' },
    { id: 'production', label: 'tabProduction' },
    { id: 'system', label: 'tabSystem' },
    { id: 'market', label: 'tabMarket' },
  ];

  // Hash routing (#/status): works on any static host and from a file preview.
  const fromHash = (): Route => {
    const id = location.hash.replace(/^#\/?/, '') as Route;
    return id === 'control' || tabs.some((x) => x.id === id) ? id : 'status';
  };
  let tab = $state<Route>(fromHash());

  // One snapshot poll for every view.
  $effect(() => startLive());

  $effect(() => {
    const onHash = () => {
      tab = fromHash();
      window.scrollTo({ top: 0 });
    };
    window.addEventListener('hashchange', onHash);
    return () => window.removeEventListener('hashchange', onHash);
  });

  $effect(() => {
    document.documentElement.lang = i18n.lang;
    document.title = `${t('appName')} – ${tab === 'control' ? t('controlRoom') : t(tabs.find((x) => x.id === tab)!.label)}`;
  });
</script>

{#if tab === 'control'}
  <ControlRoom />
{:else}
<header>
  <div class="brand">
    <img src="./favicon.svg" alt="" width="32" height="32" />
    <div>
      <h1>{t('appName')}</h1>
      <div class="muted small">{t('tagline')}</div>
    </div>
  </div>
  <div class="actions">
    <a class="wall-link" href="#/control" title={t('controlRoomTip')}>{t('controlRoomOpen')}</a>
    <button class="lang" onclick={() => setLang(i18n.lang === 'fi' ? 'en' : 'fi')}>{t('language')}</button>
  </div>
</header>

<nav aria-label={t('appName')}>
  {#each tabs as x (x.id)}
    <a href="#/{x.id}" class:active={tab === x.id} aria-current={tab === x.id ? 'page' : undefined}>{t(x.label)}</a>
  {/each}
</nav>

<main>
  {#if DEMO}
    <p class="demo small">{t('demoData')}</p>
  {/if}
  {#if tab === 'status'}
    <Status />
  {:else if tab === 'transfers'}
    <Transfers />
  {:else if tab === 'production'}
    <Production />
  {:else if tab === 'system'}
    <System />
  {:else}
    <Market />
  {/if}
</main>

<footer class="muted small">
  <p>{t('dataSources')}</p>
  <p>
    <!-- Same line as the Android app's splash (strings.xml "copyright"). -->
    © 2026 Kauto Huopio ·
    <a href="https://github.com/khuopio/voimakiikari" rel="noopener">{t('sourceCode')}</a>
  </p>
</footer>
{/if}

<style>
  header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    max-width: 1100px;
    margin: 0 auto;
    padding: 16px 16px 8px;
  }
  .brand { display: flex; align-items: center; gap: 10px; }
  .brand img { border-radius: 8px; }
  h1 { font-size: 1.3rem; }
  .actions { display: flex; gap: 8px; align-items: center; }
  .wall-link {
    color: var(--primary);
    text-decoration: none;
    border: 1px solid var(--outline);
    border-radius: 999px;
    padding: 6px 14px;
    white-space: nowrap;
  }
  /* The control room is meant for big screens; phones do not get the link. */
  @media (max-width: 900px) {
    .wall-link { display: none; }
  }
  .lang {
    background: none;
    border: 1px solid var(--outline);
    border-radius: 999px;
    padding: 6px 14px;
    cursor: pointer;
  }
  nav {
    display: flex;
    gap: 4px;
    max-width: 1100px;
    margin: 0 auto;
    padding: 0 12px;
    overflow-x: auto;
    border-bottom: 1px solid var(--outline);
  }
  nav a {
    padding: 10px 12px;
    color: var(--muted);
    text-decoration: none;
    white-space: nowrap;
    border-bottom: 3px solid transparent;
  }
  nav a.active { color: var(--primary); border-bottom-color: var(--primary); font-weight: 600; }
  main { max-width: 1100px; margin: 0 auto; padding: 16px; }
  .demo {
    margin: 0 0 12px;
    padding: 6px 10px;
    border-radius: 8px;
    background: color-mix(in srgb, #f9a825 20%, transparent);
  }
  footer { max-width: 1100px; margin: 16px auto 0; padding: 8px 16px 32px; border-top: 1px solid var(--outline); }
  footer p { margin: 4px 0; }
  footer a { color: inherit; }

  /* On phones the tabs move to a bar at the bottom, like the app. */
  @media (max-width: 640px) {
    nav {
      position: fixed;
      bottom: 0;
      left: 0;
      right: 0;
      z-index: 10;
      justify-content: space-around;
      background: var(--surface);
      border-top: 1px solid var(--outline);
      border-bottom: none;
      padding: 0 4px env(safe-area-inset-bottom);
    }
    nav a { padding: 12px 6px; font-size: 0.85rem; border-bottom: none; border-top: 3px solid transparent; }
    nav a.active { border-top-color: var(--primary); }
    footer { padding-bottom: 80px; }
  }
</style>
