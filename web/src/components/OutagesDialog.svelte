<script lang="ts">
  import { t } from '../lib/i18n.svelte';
  import OutagesCard from './OutagesCard.svelte';
  import TransmissionCard from './TransmissionCard.svelte';

  /** Every production and interconnector outage in one window, opened from the control room's outage lines. */
  let { onclose }: { onclose: () => void } = $props();

  let dialog: HTMLDialogElement;
  $effect(() => {
    dialog.showModal();
    return () => dialog.close();
  });
</script>

<dialog
  bind:this={dialog}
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
      <h2 id="outages-dialog-title">{t('outagesDialogTitle')}</h2>
      <button class="close" onclick={onclose} aria-label={t('close')}>✕</button>
    </div>
    <div class="cards">
      <OutagesCard />
      <TransmissionCard />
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
  dialog::backdrop { background: rgba(0, 0, 0, 0.5); }
  .body { padding: 0 1.25rem 1.25rem; min-height: 16rem; }
  /* The title and the close button stay in sight while a long list scrolls. */
  .top { position: sticky; top: 0; display: flex; align-items: center; justify-content: space-between; gap: 0.75rem; padding: 0.8rem 0; background: var(--bg); }
  h2 { font-size: 1.3rem; margin: 0; }
  .close { background: none; border: none; font-size: 1.3rem; cursor: pointer; color: inherit; padding: 0.25rem 0.5rem; }
  .cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(28rem, 100%), 1fr)); gap: 1rem; align-items: start; }
  .cards > :global(.card) { margin-top: 0; }
</style>
