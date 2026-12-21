<script lang="ts" generics="T">
  import type { Snippet } from 'svelte'
  import { t } from '../lib/i18n.svelte'

  // Kortelių lentyna (stotims ir viešiems grojaraščiams): viena eilė, kortelę piešia `card`.
  let { title, href = '', items, loading = false, card }:
    { title: string; href?: string; items: T[]; loading?: boolean; card: Snippet<[T]> } = $props()
</script>

{#if loading || items.length}
  <section>
    <header>
      <h2>{#if href}<a {href}>{title}</a>{:else}{title}{/if}</h2>
      {#if href}<a class="all" {href}>{t('Rodyti viską', 'Show all')}</a>{/if}
    </header>
    <div class="grid">
      {#if loading && !items.length}
        {#each Array(7) as _}<div class="ghost"><div></div><p></p><p></p></div>{/each}
      {:else}
        {#each items.slice(0, 14) as x ((x as { uuid?: string }).uuid ?? (x as { id?: string }).id)}{@render card(x)}{/each}
      {/if}
    </div>
  </section>
{/if}

<style>
  section { margin: 0 0 28px; }
  header { display: flex; align-items: baseline; justify-content: space-between; padding: 0 12px; margin-bottom: 4px; }
  h2 { font-size: 24px; margin: 0; letter-spacing: -.02em; }
  h2 a:hover { text-decoration: underline; }
  .all { color: var(--dim); font-size: 14px; font-weight: 700; }
  .all:hover { text-decoration: underline; color: var(--text); }
  .grid { display: grid; grid-auto-flow: column; grid-auto-columns: minmax(160px, 1fr); overflow-x: auto; scrollbar-width: none;
          grid-template-rows: auto; }
  @media (min-width: 761px) {
    .grid { grid-auto-flow: row; grid-template-columns: repeat(auto-fill, minmax(168px, 1fr)); grid-template-rows: auto; grid-auto-rows: 0; overflow: hidden; row-gap: 0; }
  }
  .grid::-webkit-scrollbar { display: none; }
  .ghost { padding: 12px; }
  .ghost div { aspect-ratio: 1; border-radius: 6px; background: var(--hover); margin-bottom: 10px; }
  .ghost p { height: 12px; border-radius: 6px; background: var(--hover); margin: 8px 0; width: 80%; }
  .ghost p + p { width: 50%; }
  @media (max-width: 760px) {
    header { padding: 0; margin-bottom: 12px; }
    h2 { font-size: 22px; }
    .all { display: none; }
    .grid { grid-auto-columns: 140px; gap: 14px; margin: 0 -16px; padding: 0 16px; }
    .ghost { padding: 0; }
  }
</style>
