<script lang="ts">
  import { t } from '../lib/i18n.svelte';

  let { title }: { title: string } = $props();
</script>

<section class="card">
  <h2>{title}</h2>
  <p class="muted">{t('comingSoon')}</p>
</section>
