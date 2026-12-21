<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { dialog } from '../lib/dialog.svelte'

  const d = $derived(dialog.cur)
  let okBtn = $state<HTMLButtonElement>()
  let field = $state<HTMLInputElement>()
  $effect(() => { if (d && field) { field.focus(); field.select() } else if (d && okBtn) okBtn.focus() })

  function key(e: KeyboardEvent) {
    if (!d) return
    if (e.key === 'Escape') { e.preventDefault(); d.done(false) }
  }
</script>

<svelte:window onkeydown={key} />

{#if d}
  <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
  <div class="back" onclick={(e) => { if (e.target === e.currentTarget) d.done(false) }}>
    <div class="box" role="alertdialog" aria-modal="true" aria-labelledby="dlg-t" aria-describedby={d.text ? 'dlg-x' : undefined}>
      <h2 id="dlg-t">{d.title}</h2>
      {#if d.text}<p id="dlg-x">{d.text}</p>{/if}
      {#if d.input}
        <form onsubmit={(e) => { e.preventDefault(); d.done(true) }}>
          <input bind:this={field} bind:value={d.value} placeholder={d.input.placeholder || ''} maxlength={d.input.max || 60} aria-labelledby="dlg-t" />
        </form>
      {/if}
      <div class="btns">
        <button class="cancel" onclick={() => d.done(false)}>{d.cancel || t('Atšaukti', 'Cancel')}</button>
        <button class="ok" bind:this={okBtn} onclick={() => d.done(true)}>{d.ok}</button>
      </div>
    </div>
  </div>
{/if}

<style>
  .back { position: fixed; inset: 0; z-index: 100; background: var(--scrim); display: grid; place-items: center; padding: 16px; animation: fade .15s ease-out; }
  .box { width: 100%; max-width: 420px; background: var(--menu); border-radius: 12px; padding: 24px; box-shadow: 0 16px 48px rgba(0, 0, 0, .6); animation: pop .18s ease-out; }
  h2 { margin: 0; font-size: 20px; letter-spacing: -.01em; overflow-wrap: anywhere; }
  p { margin: 10px 0 0; color: var(--dim); font-size: 15px; line-height: 1.45; overflow-wrap: anywhere; }
  input { width: 100%; margin-top: 16px; font: inherit; font-size: 16px; color: var(--text); background: var(--menu-field); border: 1px solid var(--outline-2);
          border-radius: 6px; padding: 11px 12px; outline: 0; caret-color: var(--accent); }
  input:focus { border-color: var(--text); }
  .btns { display: flex; justify-content: flex-end; gap: 8px; margin-top: 24px; }
  button { font-weight: 700; font-size: 15px; padding: 11px 22px; border-radius: 999px; transition: transform .1s; }
  button:hover { transform: scale(1.04); }
  .cancel { color: var(--text); }
  .cancel:hover { background: color-mix(in srgb, var(--text) 8%, transparent); }
  .ok { background: var(--accent); color: #000; }
  @keyframes fade { from { opacity: 0; } }
  @keyframes pop { from { opacity: 0; transform: scale(.96); } }
  @media (max-width: 760px) {
    .back { place-items: end center; padding: 0; }
    .box { max-width: none; border-radius: 16px 16px 0 0; padding: 24px 20px max(20px, env(safe-area-inset-bottom)); animation: up .2s ease-out; }
    .btns { flex-direction: column-reverse; }
    button { padding: 14px; width: 100%; }
  }
  @keyframes up { from { transform: translateY(100%); } }
</style>
