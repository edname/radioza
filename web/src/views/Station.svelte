<script lang="ts">
  import { untrack } from 'svelte'
  import { byCountry, notHere, playable, station as fetchStation, type Station } from '../lib/api'
  import { tint } from '../lib/art'
  import { countryName, flag } from '../lib/countries'
  import { genreName } from '../lib/genres'
  import { isFav, lib, toggleFav } from '../lib/library.svelte'
  import { play, player, toggle } from '../lib/player.svelte'
  import { share } from '../lib/share.svelte'
  import Cover from '../components/Cover.svelte'
  import CopySong from '../components/CopySong.svelte'
  import Icon from '../components/Icon.svelte'
  import StationMenu from '../components/StationMenu.svelte'
  import StationRow from '../components/StationRow.svelte'
  import SongHistory from '../components/SongHistory.svelte'
  import { fetchSongs, type Song } from '../lib/songs'
  import { t } from '../lib/i18n.svelte'
  import { hasTitle, viewTitle } from '../lib/ssr.svelte'

  // Stoties puslapis (#/s/<uuid>, dalinimosi nuoroda radioza.lt/s/<uuid>): didelis ▶, ♥, „Dalintis“, tos šalies stotys.
  let { id }: { id: string } = $props()
  let st = $state<Station | null>(null)
  let missing = $state(false)
  let more = $state<Station[]>([])
  let songs = $state<Song[]>([])

  const known = (u: string) =>
    [player.station, ...lib.favorites, ...lib.recent, ...lib.playlists.flatMap((p) => p.stations)].find((s) => s?.uuid === u) || null

  // Tik nuo `id`: anksčiau `known()` skaitė grotuvą ir biblioteką, todėl kiekvienas grotuvo būsenos pokytis
  // (pvz. strigimas, „kas groja“) išvalydavo ir iš naujo krovė „Daugiau – …“ – logotipai mirksėjo (2026-12-04).
  $effect(() => {
    const u = id
    untrack(() => run(u))
    return () => { document.title = viewTitle() }
  })

  function run(u: string) {
    st = known(u)
    missing = false
    more = []
    songs = []
    fetchSongs(u).then((l) => { if (id === u) songs = l })
    const show = (s: Station) => {
      st = s
      document.title = hasTitle() ? viewTitle() : `${s.name} – RadioZA`
      byCountry(s.country, 40).then((l) => (more = l.filter((x) => x.uuid !== s.uuid).slice(0, 20))).catch(() => {})
    }
    if (st) show(st)
    // Šviežia informacija iš katalogo (adresai keičiasi); nėra – stotis išimta iš katalogo.
    fetchStation(u).then((s) => (s ? show(s) : !st && (missing = true))).catch(() => { if (!st) missing = true })
  }

  const mine = $derived(!!st && player.station?.uuid === st.uuid)
  const on = $derived(mine && (player.state === 'playing' || player.state === 'loading'))
  function playIt() {
    if (!st) return
    if (mine) toggle()
    else play(st, [st, ...more])
  }
</script>

<div class="page" style="--c:{tint(st?.name || id, 32)}">
  {#if st}
    <header>
      <div class="art"><Cover station={st} size="100%" radius={6} /></div>
      <div class="ht">
        <small>{t('Radijo stotis', 'Radio station')}</small>
        <h1 class:long={st.name.length > 18}>{st.name}</h1>
        <p>
          <a href="#/country/{st.country}">{flag(st.country)} {countryName(st.country)}</a>
          {#if st.codec || st.bitrate}<span> · {[st.codec, st.bitrate ? `${st.bitrate} kbps` : ''].filter(Boolean).join(' ')}</span>{/if}
        </p>
        {#if mine && player.song}<p class="song"><Icon name="radio" size={16} /> <CopySong song={player.song} /></p>{/if}
      </div>
    </header>
    <div class="bar">
      <button class="big" onclick={playIt} disabled={!playable(st)} aria-label={on ? t('Pauzė', 'Pause') : t('Groti', 'Play')}>
        {#if mine && player.state === 'loading'}<span class="spin"></span>{:else}<Icon name={on ? 'pause' : 'play'} size={26} />{/if}
      </button>
      <button class="ic" class:on={isFav(st.uuid)} onclick={() => st && toggleFav(st)} aria-label={t('Mėgstama', 'Like')} title={t('Mėgstama', 'Like')}>
        <Icon name="heart" size={30} filled={isFav(st.uuid)} /></button>
      <button class="pill" onclick={() => st && share(st)}><Icon name="share" size={18} />{t('Dalintis', 'Share')}</button>
      <StationMenu station={st} />
    </div>
    {#if !playable(st)}<p class="err">{notHere()}</p>
    {:else if mine && player.state === 'error'}<p class="err">{player.error}</p>{/if}
    {#if st.tags.length}
      <div class="tags">{#each st.tags.slice(0, 8) as tag}<a href="#/tag/{encodeURIComponent(tag)}">{genreName(tag)}</a>{/each}</div>
    {/if}
    <div class="songs"><SongHistory songs={mine && player.history.length ? player.history : songs} current={mine ? player.song : ''} limit={10} /></div>
    {#if more.length}
      <h2>{t(`Daugiau – ${countryName(st.country)}`, `More from ${countryName(st.country)}`)}</h2>
      <div class="rows">{#each more as s, i (s.uuid)}<StationRow station={s} n={i + 1} list={more} />{/each}</div>
    {/if}
  {:else if missing}
    <div class="none">
      <h1>{t('Stotis nerasta', 'Station not found')}</h1>
      <p>{t('Galbūt ji nebetransliuoja arba išimta iš katalogo.', 'It may have stopped broadcasting or been removed from the catalogue.')}</p>
      <a class="pill" href="#/search">{t('Ieškoti kitos stoties', 'Find another station')}</a>
    </div>
  {:else}
    <p class="none">{t('Įkeliama…', 'Loading…')}</p>
  {/if}
</div>

<style>
  .page { margin: -64px -12px 0; min-height: 100%; --h: color-mix(in srgb, var(--c) var(--wash), var(--panel)); }
  header { display: flex; align-items: flex-end; gap: 24px; padding: 88px 24px 24px; background: linear-gradient(180deg, var(--h), color-mix(in srgb, var(--h) 45%, var(--panel))); }
  .art { width: 232px; height: 232px; flex: none; box-shadow: 0 4px 60px var(--shadow); border-radius: 6px; }
  .ht { min-width: 0; }
  small { font-size: 14px; font-weight: 700; }
  h1 { font-size: clamp(36px, 6vw, 80px); line-height: 1.05; margin: 6px 0 12px; letter-spacing: -.04em; font-weight: 900; overflow-wrap: anywhere; }
  h1.long { font-size: clamp(30px, 4.5vw, 56px); }
  header p { margin: 0; font-size: 14px; color: color-mix(in srgb, var(--text) 85%, transparent); }
  header a:hover { text-decoration: underline; }
  .song { margin-top: 10px !important; color: var(--accent-text) !important; display: flex; align-items: center; gap: 6px; font-weight: 600; }
  .bar { display: flex; align-items: center; gap: 22px; padding: 24px; background: linear-gradient(180deg, color-mix(in srgb, var(--h) 30%, var(--panel)), transparent 232px); }
  .big { width: 56px; height: 56px; border-radius: 50%; background: var(--accent); color: #000; display: grid; place-items: center; transition: transform .1s; }
  .big:hover:not(:disabled) { transform: scale(1.05); }
  .big:disabled { opacity: .4; cursor: default; }
  .ic { color: var(--dim); display: grid; place-items: center; } .ic:hover { color: var(--text); } .ic.on { color: var(--accent-text); }
  .pill { display: inline-flex; align-items: center; gap: 8px; border: 1px solid var(--outline-2); border-radius: 999px; padding: 8px 16px; font-size: 14px; font-weight: 700; color: var(--text); }
  .pill:hover { border-color: var(--text); transform: scale(1.03); }
  .spin { width: 22px; height: 22px; border: 3px solid rgba(0, 0, 0, .25); border-top-color: #000; border-radius: 50%; animation: s 1s linear infinite; }
  @keyframes s { to { transform: rotate(360deg); } }
  .err { color: var(--danger); padding: 0 24px; margin: 0; }
  .songs { padding: 0 16px; max-width: 760px; }
  .tags { display: flex; flex-wrap: wrap; gap: 8px; padding: 0 24px 8px; }
  .tags a { background: color-mix(in srgb, var(--text) 8%, transparent); border-radius: 999px; padding: 6px 14px; font-size: 13px; }
  .tags a:hover { background: color-mix(in srgb, var(--text) 16%, transparent); }
  h2 { font-size: 22px; margin: 24px 24px 12px; letter-spacing: -.01em; }
  .rows { padding: 0 12px 24px; }
  .none { padding: 96px 24px; text-align: center; color: var(--dim); }
  .none h1 { color: var(--text); font-size: 32px; }
  .none .pill { margin-top: 16px; }
  @media (max-width: 760px) {
    .page { margin: -8px -16px 0; }
    header { flex-direction: column; align-items: center; text-align: center; gap: 16px; padding: 32px 16px 16px; }
    .art { width: 200px; height: 200px; }
    header p { justify-content: center; }
    h1, h1.long { font-size: 28px; margin: 4px 0 6px; }
    .song { justify-content: center; }
    .bar { padding: 8px 16px 16px; gap: 18px; }
    .big { order: 9; margin-left: auto; }
    .tags { padding: 0 16px 8px; }
    h2 { margin: 20px 16px 10px; }
    .rows { padding: 0 16px 24px; }
  }
</style>
