<script lang="ts">
  import { i18n, setLang, t, type Lang } from '../lib/i18n.svelte'

  // Kalbos perjungiklis „LT | EN“ (šoninės juostos apačia ir bibliotekos puslapis telefone).
  const LANGS: [Lang, string][] = [['lt', 'LT'], ['en', 'EN']]
</script>

<span class="ls" role="group" aria-label={t('Kalba', 'Language')}>
  {#each LANGS as [l, name], i (l)}
    {#if i}<span class="sep" aria-hidden="true">|</span>{/if}
    <button class:on={i18n.lang === l} aria-pressed={i18n.lang === l} lang={l} onclick={() => setLang(l)}
      title={l === 'lt' ? 'Lietuvių' : 'English'}>{name}</button>
  {/each}
</span>

<style>
  .ls { display: inline-flex; align-items: center; gap: 2px; font: 700 11px/1 ui-monospace, SFMono-Regular, Menlo, monospace; letter-spacing: .04em; }
  button { color: var(--dim); padding: 5px 6px; border-radius: 4px; }
  button:hover { color: var(--text); }
  button.on { color: var(--accent-text); background: color-mix(in srgb, var(--accent) 14%, transparent); }
  .sep { color: var(--track); }
</style>
