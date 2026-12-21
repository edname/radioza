<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { update, reload } from '../lib/update.svelte'
</script>

{#if update.ready && !update.hidden}
  <div class="pill" role="status">
    <span>{t('Yra nauja RadioZA versija', 'A new version of RadioZA is available')}</span>
    <button class="go" onclick={reload}>{t('Atnaujinti', 'Update')}</button>
    <button class="x" onclick={() => (update.hidden = true)} aria-label={t('Vėliau', 'Later')} title={t('Vėliau', 'Later')}>✕</button>
  </div>
{/if}

<style>
  .pill {
    position: fixed; top: 14px; left: 50%; transform: translateX(-50%); z-index: 60;
    display: flex; align-items: center; gap: 10px; padding: 6px 6px 6px 16px;
    background: var(--menu); border: 1px solid var(--menu-field); border-radius: 999px; box-shadow: 0 8px 24px var(--shadow);
    font-size: 13px; font-weight: 600; color: var(--text); white-space: nowrap; animation: in .25s ease-out;
  }
  .go { background: var(--accent); color: #000; font-weight: 700; padding: 7px 14px; border-radius: 999px; }
  .go:hover { filter: brightness(1.08); }
  .x { color: var(--dim); padding: 4px 8px; border-radius: 999px; }
  .x:hover { color: var(--text); background: var(--active); }
  @keyframes in { from { opacity: 0; transform: translate(-50%, -8px); } }
  @media (prefers-reduced-motion: reduce) { .pill { animation: none; } }
</style>
