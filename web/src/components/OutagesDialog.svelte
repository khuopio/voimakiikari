<script lang="ts">
  import { fuelsOfType, THERMAL_FUELS } from '../lib/outages';
  import { productionTypes } from '../lib/registry';
  import { localName, t } from '../lib/i18n.svelte';
  import OutagesCard from './OutagesCard.svelte';
  import TransmissionCard from './TransmissionCard.svelte';

  /**
   * Production and interconnector outages in one window, opened from the control room.
   * With [type], a production type's key, only that type's outages until "show all" is pressed.
   */
  let { type = null, onclose }: { type?: string | null; onclose: () => void } = $props();

  let all = $state(false);
  const row = $derived(all ? undefined : productionTypes.find((p) => p.key === type));
  const fuels = $derived(row ? fuelsOfType(row.key) : null);
  const thermal = $derived(fuels === THERMAL_FUELS);
  const title = $derived(
    row ? `${t('outagesDialogTitle')}: ${thermal ? t('outagesThermal') : localName(row)}` : t('outagesDialogTitle'),
  );

  let dialog: HTMLDialogElement;
  $effect(() => {
    dialog.showModal();
    return () => dialog.close();
  });
</script>

<dialog
  bind:this={dialog}
  class={{ narrow: row }}
  aria-labelledby="outages-dialog-title"
  oncancel={(e) => {
    e.preventDefault();
    onclose();
  }}
  onclick={(e) => {
    // A click on the backdrop lands on the dialog itself.
    if (e.target === dialog) onclose();
  }}
>
  <div class="body">
    <div class="top">
      <h2 id="outages-dialog-title">{title}</h2>
      <div class="buttons">
        {#if row}<button class="all" onclick={() => (all = true)}>{t('outagesShowAll')}</button>{/if}
        <button class="close" onclick={onclose} aria-label={t('close')}>✕</button>
      </div>
    </div>
    {#if thermal}<p class="muted small">{t('outagesThermalNote')}</p>{/if}
    <div class="cards">
      <OutagesCard {fuels} />
      {#if !row}<TransmissionCard />{/if}
    </div>
  </div>
</dialog>

<style>
  dialog {
    width: min(76rem, calc(100vw - 2rem));
    max-height: calc(100vh - 4rem);
    border: 1px solid var(--outline);
    border-radius: 0.75rem;
    padding: 0;
    background: var(--bg);
    color: inherit;
  }
  dialog.narrow { width: min(46rem, calc(100vw - 2rem)); }
  dialog::backdrop { background: rgba(0, 0, 0, 0.5); }
  .body { padding: 0 1.25rem 1.25rem; min-height: 16rem; }
  /* The title and the close button stay in sight while a long list scrolls. */
  .top { position: sticky; top: 0; display: flex; align-items: center; justify-content: space-between; gap: 0.75rem; padding: 0.8rem 0; background: var(--bg); }
  h2 { font-size: 1.3rem; margin: 0; }
  .close { background: none; border: none; font-size: 1.3rem; cursor: pointer; color: inherit; padding: 0.25rem 0.5rem; }
  .buttons { display: flex; align-items: center; gap: 0.5rem; flex: none; }
  .all { background: none; border: 1px solid var(--outline); border-radius: 999px; padding: 0.3rem 0.8rem; font-size: 0.8rem; cursor: pointer; }
  p { margin: 0 0 0.8rem; }
  .cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(28rem, 100%), 1fr)); gap: 1rem; align-items: start; }
  .cards > :global(.card) { margin-top: 0; }
</style>
