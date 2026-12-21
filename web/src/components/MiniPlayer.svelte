<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { isFav, toggleFav } from '../lib/library.svelte'
  import { lastSong, player, skip, toggle } from '../lib/player.svelte'
  import { ago } from '../lib/songs'
  import Cover from './Cover.svelte'
  import Icon from './Icon.svelte'
  import { tint } from '../lib/art'

  let { open }: { open: () => void } = $props()
  const st = $derived(player.station)
  const on = $derived(player.state === 'playing' || player.state === 'loading')
</script>

{#if st}
  <div class="mini dark" style="background:{tint(st.name, 22)}">
    <button class="body" onclick={open} aria-label={t('Atidaryti grotuvą', 'Open player')}>
      <Cover station={st} size={40} />
      <span class="txt">
        <span class="name">{st.name}</span>
        <span class="sub" class:song={!!player.song && !(on && player.slow)} class:err={player.state === 'error'} class:warn={on && !!player.slow}>
          {player.state === 'error' ? player.error : on && player.slow ? player.slow : player.song || (lastSong() ? `${ago(lastSong()!.t)}: ${lastSong()!.title}` : player.state === 'loading' ? t('Jungiamasi…', 'Connecting…') : 'RadioZA')}
        </span>
      </span>
    </button>
    <button class="ic" class:on={isFav(st.uuid)} onclick={() => toggleFav(st)} aria-label={t('Mėgstama', 'Like')}><Icon name="heart" size={22} filled={isFav(st.uuid)} /></button>
    {#if on && player.slow && player.queue.length > 1}<button class="ic" onclick={() => skip(1)} aria-label={t('Kita stotis', 'Next station')}><Icon name="next" size={22} /></button>{/if}
    <button class="ic" onclick={toggle} aria-label={on ? t('Pauzė', 'Pause') : t('Groti', 'Play')}><Icon name={on ? 'pause' : 'play'} size={24} /></button>
    {#if on}<span class="prog" class:go={player.state === 'playing'}></span>{/if}
  </div>
{/if}

<style>
  .mini { position: relative; display: flex; align-items: center; gap: 4px; margin: 0 8px; padding: 8px; border-radius: 6px; overflow: hidden; }
  .body { flex: 1; display: flex; align-items: center; gap: 10px; min-width: 0; text-align: left; }
  .txt { display: flex; flex-direction: column; min-width: 0; }
  .name { font-size: 14px; font-weight: 700; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .sub { font-size: 13px; color: rgba(255, 255, 255, .7); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .sub.song { color: var(--accent-text); }
  .sub.err { color: #ffb3b3; }
  .sub.warn { color: #ffc46b; }
  .ic { padding: 8px; display: grid; place-items: center; }
  .ic.on { color: var(--accent-text); }
  .prog { position: absolute; left: 8px; right: 8px; bottom: 0; height: 2px; background: rgba(255, 255, 255, .25); }
  .prog.go { background: linear-gradient(90deg, transparent, #fff, transparent) no-repeat; background-size: 40% 100%; animation: s 2.4s linear infinite; }
  @keyframes s { from { background-position: -40% 0; } to { background-position: 140% 0; } }
</style>
