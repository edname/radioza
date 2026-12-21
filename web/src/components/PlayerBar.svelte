<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { countryName, flag } from '../lib/countries'
  import { isFav, toggleFav } from '../lib/library.svelte'
  import { lastSong, player, setVolume, skip, toggle, toggleMute } from '../lib/player.svelte'
  import { ago } from '../lib/songs'
  import { share } from '../lib/share.svelte'
  import { geek, toggleGeek } from '../lib/geek.svelte'
  import CopySong from './CopySong.svelte'
  import Cover from './Cover.svelte'
  import Icon from './Icon.svelte'

  const st = $derived(player.station)
  const on = $derived(player.state === 'playing' || player.state === 'loading')
  const vol = $derived(player.muted ? 0 : player.volume)
</script>

<footer class="bar">
  <div class="left">
    {#if st}
      <Cover station={st} size={56} />
      <div class="txt">
        <a class="name" href="#/s/{st.uuid}" title={t('Stoties puslapis', 'Station page')}>{st.name}</a>
        <div class="sub" class:song={!!player.song}>{#if player.song}<CopySong song={player.song} />{:else if lastSong()}{@const l = lastSong()!}<span class="last" title={t('Stotis dabartinės dainos dar nepasakė – paskutinė žinoma', 'The station hasn’t sent the current song yet – last known')}>{ago(l.t)}: <CopySong song={l.title} /></span>{:else}{flag(st.country)} {countryName(st.country)}{/if}</div>
      </div>
      <button class="fav" class:on={isFav(st.uuid)} onclick={() => toggleFav(st)} aria-label={t('Mėgstama', 'Like')}>
        <Icon name="heart" size={18} filled={isFav(st.uuid)} />
      </button>
      <button class="fav" onclick={() => share(st)} aria-label={t('Dalintis', 'Share')} title={t('Dalintis', 'Share')}><Icon name="share" size={17} /></button>
    {/if}
  </div>
  <div class="center">
    <div class="ctl">
      <button class="sm" onclick={() => skip(-1)} disabled={!st} aria-label={t('Ankstesnė stotis', 'Previous station')}><Icon name="prev" size={18} /></button>
      <button class="pp" onclick={toggle} disabled={!st} aria-label={on ? t('Pauzė', 'Pause') : t('Groti', 'Play')}>
        {#if player.state === 'loading'}<span class="spin"></span>{:else}<Icon name={on ? 'pause' : 'play'} size={18} />{/if}
      </button>
      <button class="sm" onclick={() => skip(1)} disabled={!st} aria-label={t('Kita stotis', 'Next station')}><Icon name="next" size={18} /></button>
    </div>
    <div class="status">
      {#if player.state === 'error'}<span class="err">{player.error}</span>
      {:else if st && on && player.slow}
        <span class="warn">{player.slow}</span>
        {#if player.queue.length > 1}<button class="alt" onclick={() => skip(1)}>{t('Kita stotis', 'Next station')}</button>{/if}
      {:else if st && on}
        <span class="meta">{player.state === 'loading' ? t('Jungiamasi…', 'Connecting…') : [player.kbps && `${player.kbps} kbps`, player.lowered && t('prastesnė kokybė', 'lower quality')].filter(Boolean).join(' · ')}</span>
      {:else}<span class="meta">{st ? t('Sustabdyta', 'Paused') : t('Pasirink stotį', 'Pick a station')}</span>{/if}
    </div>
  </div>
  <div class="right">
    <button class="sm geek" class:on={geek.on} onclick={toggleGeek} aria-label={t('Geek režimas', 'Geek mode')} aria-pressed={geek.on} title={t('Geek režimas – kaip srautas keliauja per serverį (G)', 'Geek mode – how the stream travels through the server (G)')}>&lt;/&gt;</button>
    <button class="sm" onclick={toggleMute} aria-label={t('Nutildyti', 'Mute')}><Icon name={vol === 0 ? 'mute' : 'volume'} size={18} /></button>
    <input type="range" min="0" max="1" step="0.01" value={vol} style="--v:{vol * 100}%"
      oninput={(e) => setVolume(+(e.currentTarget as HTMLInputElement).value)} aria-label={t('Garsumas', 'Volume')} />
  </div>
</footer>

<style>
  .bar { display: grid; grid-template-columns: minmax(180px, 30%) 1fr minmax(180px, 30%); align-items: center; height: 72px; padding: 0 8px; }
  .left { display: flex; align-items: center; gap: 14px; min-width: 0; }
  .txt { min-width: 0; }
  .name:hover { text-decoration: underline; }
  .name { display: block; font-size: 14px; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .sub { font-size: 12px; color: var(--dim); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .sub.song { color: var(--accent-text); }
  .last { display: flex; gap: 4px; min-width: 0; white-space: nowrap; } .last :global(.song) { flex: 1; }
  .fav { color: var(--dim); padding: 6px; } .fav:hover { color: var(--text); } .fav.on { color: var(--accent-text); }
  .center { display: flex; flex-direction: column; align-items: center; gap: 6px; max-width: 720px; width: 100%; justify-self: center; }
  .ctl { display: flex; align-items: center; gap: 20px; }
  .sm { color: var(--dim); display: grid; place-items: center; padding: 4px; }
  .sm:hover:not(:disabled) { color: var(--text); }
  .sm:disabled, .pp:disabled { opacity: .4; }
  .pp { width: 32px; height: 32px; border-radius: 50%; background: var(--btn); color: var(--on-btn); display: grid; place-items: center; }
  .pp:hover:not(:disabled) { transform: scale(1.06); }
  .spin { width: 14px; height: 14px; border: 2px solid var(--on-btn); border-right-color: transparent; border-radius: 50%; animation: r .8s linear infinite; }
  @keyframes r { to { transform: rotate(360deg); } }
  .status { display: flex; align-items: center; gap: 8px; width: 100%; font-size: 11px; color: var(--dim); min-height: 16px; justify-content: center; }
  .err { color: var(--danger); font-size: 12px; }
  .meta { white-space: nowrap; }
  .warn { color: var(--warn); font-size: 12px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .alt { font-size: 11px; font-weight: 700; color: var(--text); border: 1px solid color-mix(in srgb, var(--text) 35%, transparent); border-radius: 999px; padding: 2px 10px; white-space: nowrap; }
  .alt:hover { border-color: var(--text); transform: scale(1.04); }
  .right { display: flex; align-items: center; justify-content: flex-end; gap: 8px; padding-right: 8px; }
  input[type=range] { width: 100px; }
  .geek { font: 700 11px/1 ui-monospace, SFMono-Regular, Menlo, monospace; letter-spacing: -.02em; padding: 5px 6px; border-radius: 4px; margin-right: 6px; }
  .geek.on { color: var(--accent-text); background: color-mix(in srgb, var(--accent) 14%, transparent); }
</style>
