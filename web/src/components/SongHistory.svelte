<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { ago, clock, locale, type Song } from '../lib/songs'
  import CopySong from './CopySong.svelte'

  // „Neseniai grojo“ – stoties dainų istorija (lib/songs.ts). Paspaudus dainą – nukopijuojama (CopySong).
  let { songs, current = '', limit = 20 }: { songs: Song[]; current?: string; limit?: number } = $props()
  let now = $state(Date.now())
  $effect(() => {
    const t = setInterval(() => (now = Date.now()), 30_000)
    return () => clearInterval(t)
  })
  const list = $derived(songs.slice(0, limit))
</script>

{#if list.length}
  <section class="hist" aria-label={t('Neseniai grojo', 'Recently played')}>
    <h3>{t('Neseniai grojo', 'Recently played')}</h3>
    <ol>
      {#each list as s, i (s.t + ':' + i)}
        <li class:now={i === 0 && current === s.title}>
          <span class="when" title={new Date(s.t).toLocaleString(locale())}>{i === 0 && current === s.title ? t('dabar', 'now') : clock(s.t)}</span>
          <span class="t"><CopySong song={s.title} /></span>
          <span class="ago">{i === 0 && current === s.title ? '' : ago(s.t, now)}</span>
        </li>
      {/each}
    </ol>
  </section>
{/if}

<style>
  .hist { margin-top: 20px; }
  h3 { font-size: 16px; font-weight: 700; margin: 0 0 8px; }
  ol { list-style: none; margin: 0; padding: 0; }
  li { display: grid; grid-template-columns: 52px minmax(0, 1fr) auto; gap: 10px; align-items: center; padding: 7px 8px; border-radius: 6px; color: var(--text); font-size: 14px; }
  li:hover { background: var(--hover, #1f1f1f); }
  .when { color: var(--dim); font-variant-numeric: tabular-nums; font-size: 12px; }
  .now .when, .now .t { color: var(--accent-text); font-weight: 600; }
  .t { min-width: 0; }
  .ago { color: var(--dim); font-size: 12px; white-space: nowrap; }
</style>
