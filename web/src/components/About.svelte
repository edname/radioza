<script lang="ts">
  import { go } from '../lib/router.svelte'
  import { about } from '../lib/ssr.svelte'

  // Serverio parašytas stoties / šalies aprašas rodinio apačioje (lib/ssr.svelte.ts).
  const el = $derived(about())

  const put = (node: HTMLElement) => node.replaceChildren(el!)
  // Nuorodos – tikri adresai (paieškai, naujam skirtukui), bet paspaudus lieka programėlėje: grojimas nenutrūksta.
  function click(e: MouseEvent) {
    const a = (e.target as HTMLElement).closest<HTMLAnchorElement>('a[data-id], a[data-cc]')
    if (!a || e.metaKey || e.ctrlKey || e.shiftKey || e.button) return
    e.preventDefault()
    go(a.dataset.id ? `#/s/${a.dataset.id}` : `#/country/${a.dataset.cc}`)
  }
</script>

<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
{#if el}{#key el}<div class="wrap" onclick={click} use:put></div>{/key}{/if}

<style>
  .wrap { margin: 24px 12px 32px; padding: 24px 0 0; border-top: 1px solid color-mix(in srgb, var(--text) 10%, transparent); max-width: 900px; font-size: 14px; line-height: 1.6; color: var(--dim); }
  .wrap :global(h2) { font-size: 20px; margin: 0 0 8px; color: var(--text); letter-spacing: -.01em; }
  .wrap :global(h3) { font-size: 15px; margin: 18px 0 8px; color: var(--text); }
  .wrap :global(p) { margin: 0 0 12px; }
  .wrap :global(a) { color: var(--text); text-decoration: underline; text-underline-offset: 2px; }
  .wrap :global(dl) { display: grid; grid-template-columns: max-content 1fr; gap: 4px 16px; margin: 0; }
  .wrap :global(dd) { margin: 0; color: var(--text); overflow-wrap: anywhere; }
  .wrap :global(summary) { cursor: pointer; font-weight: 700; color: var(--text); margin: 14px 0 8px; }
  .wrap :global(.links) { list-style: none; margin: 0; padding: 0; display: flex; flex-wrap: wrap; gap: 6px 8px; }
  .wrap :global(.links a) { display: block; text-decoration: none; background: color-mix(in srgb, var(--text) 8%, transparent); border-radius: 999px; padding: 4px 12px; font-size: 13px; }
  .wrap :global(.links a:hover) { background: color-mix(in srgb, var(--text) 16%, transparent); }
  @media (max-width: 760px) { .wrap { margin: 24px 0 32px; } }
</style>
