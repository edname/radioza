<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { tint } from '../lib/art'
  import { countryName, flag } from '../lib/countries'
  import { isFav, toggleFav } from '../lib/library.svelte'
  import { lastSong, player, skip, toggle } from '../lib/player.svelte'
  import { ago } from '../lib/songs'
  import SongHistory from './SongHistory.svelte'
  import { share } from '../lib/share.svelte'
  import CopySong from './CopySong.svelte'
  import Cover from './Cover.svelte'
  import Icon from './Icon.svelte'

  let { close }: { close: () => void } = $props()
  const st = $derived(player.station)
  const on = $derived(player.state === 'playing' || player.state === 'loading')
</script>

{#if st}
  <div class="full dark" style="--bg:{tint(st.name, 30)}" role="dialog" aria-label={t('Grotuvas', 'Player')}>
    <header>
      <button onclick={close} aria-label={t('Uždaryti', 'Close')}><Icon name="down" size={28} /></button>
      <span class="from"><small>{t('GROJA', 'PLAYING')}</small><b>{flag(st.country)} {countryName(st.country)}</b></span>
      <button onclick={() => share(st)} aria-label={t('Dalintis', 'Share')}><Icon name="share" size={24} /></button>
    </header>
    <div class="art"><Cover station={st} size="min(82vw, 46vh)" radius={8} /></div>
    <div class="info">
      <div class="txt">
        <a class="name" href="#/s/{st.uuid}" onclick={(e) => { e.preventDefault(); const u = st.uuid; close(); setTimeout(() => (location.hash = `#/s/${u}`), 80) }}>{st.name}</a>
        <div class="sub" class:song={!!player.song}>{#if player.song}<CopySong song={player.song} />{:else if lastSong()}{@const l = lastSong()!}<span class="last">{ago(l.t)}: <CopySong song={l.title} /></span>{:else}{st.tags.slice(0, 3).join(', ') || 'RadioZA'}{/if}</div>
      </div>
      <button class="fav" class:on={isFav(st.uuid)} onclick={() => toggleFav(st)} aria-label={t('Mėgstama', 'Like')}>
        <Icon name="heart" size={28} filled={isFav(st.uuid)} />
      </button>
    </div>
    <div class="meta">
      {#if player.state === 'error'}<span class="err">{player.error}</span>
      {:else if on && player.slow}<span class="warn">{player.slow}</span>
        {#if player.queue.length > 1}<button class="alt" onclick={() => skip(1)}>{t('Kita stotis', 'Next station')}</button>{/if}
      {:else}<span>{player.state === 'loading' ? t('Jungiamasi…', 'Connecting…') : on ? '' : t('Sustabdyta', 'Paused')}</span>
        <span>{[player.kbps && `${player.kbps} kbps`, player.lowered && t('prastesnė', 'lower quality')].filter(Boolean).join(' · ')}</span>{/if}
    </div>
    <div class="ctl">
      <button onclick={() => skip(-1)} aria-label={t('Ankstesnė stotis', 'Previous station')}><Icon name="prev" size={34} /></button>
      <button class="pp" onclick={toggle} aria-label={on ? t('Pauzė', 'Pause') : t('Groti', 'Play')}><Icon name={on ? 'pause' : 'play'} size={30} /></button>
      <button onclick={() => skip(1)} aria-label={t('Kita stotis', 'Next station')}><Icon name="next" size={34} /></button>
    </div>
    <SongHistory songs={player.history} current={player.song} limit={10} />
  </div>
{/if}

<style>
  .full { position: fixed; inset: 0; z-index: 50; display: flex; flex-direction: column; padding: max(12px, env(safe-area-inset-top)) 24px max(28px, env(safe-area-inset-bottom));
          background: linear-gradient(180deg, var(--bg) 0%, #121212 85%); animation: up .25s ease-out; overflow-y: auto; }
  @keyframes up { from { transform: translateY(100%); } }
  header { display: flex; align-items: center; justify-content: space-between; }
  .from { display: flex; flex-direction: column; align-items: center; font-size: 13px; }
  .from small { font-size: 10px; letter-spacing: .12em; color: rgba(255, 255, 255, .7); }
  .art { flex: 1; display: grid; place-items: center; padding: 24px 0; min-height: 0; }
  .art :global(.cover) { box-shadow: 0 16px 48px rgba(0, 0, 0, .5); }
  .info { display: flex; align-items: center; gap: 12px; }
  .txt { flex: 1; min-width: 0; }
  .name { display: block; font-size: 24px; font-weight: 800; letter-spacing: -.02em; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .sub { color: rgba(255, 255, 255, .7); font-size: 16px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .sub.song { color: var(--accent-text); }
  .last { display: flex; gap: 4px; min-width: 0; white-space: nowrap; } .last :global(.song) { flex: 1; }
  .fav { color: rgba(255, 255, 255, .8); } .fav.on { color: var(--accent-text); }
  .meta { display: flex; justify-content: space-between; min-height: 16px; margin-top: 18px; font-size: 12px; color: rgba(255, 255, 255, .7); }
  .err { color: #ffb3b3; }
  .meta:has(.warn) { align-items: center; gap: 10px; }
  .warn { color: #ffc46b; min-width: 0; }
  .alt { flex: none; font-size: 13px; font-weight: 700; color: #fff; border: 1px solid rgba(255, 255, 255, .5); border-radius: 999px; padding: 6px 14px; }
  .ctl { display: flex; align-items: center; justify-content: space-around; margin-top: 18px; }
  .pp { width: 68px; height: 68px; border-radius: 50%; background: #fff; color: #000; display: grid; place-items: center; }
</style>
