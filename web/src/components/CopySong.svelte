<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { copy, say } from '../lib/share.svelte'

  // Dainos pavadinimas: paspaudus nukopijuojama (įklijuoti į YouTube, Spotify…).
  let { song }: { song: string } = $props()
  let done = $state(0)
  let timer: ReturnType<typeof setTimeout> | undefined

  async function click(e: MouseEvent) {
    e.stopPropagation()
    if (!(await copy(song))) { say(song, 8000); return }
    done++
    clearTimeout(timer)
    timer = setTimeout(() => (done = 0), 1600)
  }
</script>

<button class="song" onclick={click} title={t('Nukopijuoti dainos pavadinimą', 'Copy song title')} aria-live="polite">
  {#if done}{#key done}<span class="ok">✓ {t('Nukopijuota', 'Copied')}</span>{/key}{:else}{song}{/if}
</button>

<style>
  .song { all: unset; cursor: pointer; display: block; min-width: 0; max-width: 100%; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; color: inherit; font: inherit; }
  .song:hover { text-decoration: underline; }
  .song:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; border-radius: 3px; }
  .ok { display: inline-block; font-weight: 700; animation: pop .35s cubic-bezier(.2, 1.6, .4, 1); }
  @keyframes pop { from { transform: scale(.6); opacity: 0; } }
  @media (prefers-reduced-motion: reduce) { .ok { animation: none; } }
</style>
