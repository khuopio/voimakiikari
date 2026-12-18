<script lang="ts">
  import { t } from '../lib/i18n.svelte';
  import { live } from '../lib/live.svelte';
  import { WEB_VERSION } from '../lib/version';

  /** Data sources, copyright and versions: the same lines on every view. */
  let { link = true }: { link?: boolean } = $props();
</script>

<p>{t('dataSources')}</p>
<p>{t('dataSourcesReactors')}</p>
<p>
  <!-- Same line as the Android app's splash (strings.xml "copyright"). -->
  © 2026 Kauto Huopio{#if link}{' · '}<a href="https://github.com/khuopio/voimakiikari" rel="noopener">{t('sourceCode')}</a>{/if}
</p>
<p>{t('versionLine', WEB_VERSION, live.snapshot?.serverVersion ?? '–')}</p>

<style>
  p { margin: 0; }
  a { color: inherit; }
</style>
