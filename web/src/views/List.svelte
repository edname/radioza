<script lang="ts">
  import { byCountry, byTag, type Station } from '../lib/api'
  import { countryName, flag } from '../lib/countries'
  import { genreColor, genreName } from '../lib/genres'
  import { account, copyToPlaylist, deletePlaylist, follow, isFollowing, lib, publicId, renamePlaylist, setDisplayName, setPublic } from '../lib/library.svelte'
  import { getPublic, publicUrl, type PubList } from '../lib/public.svelte'
  import { say, shareLink } from '../lib/share.svelte'
  import Mosaic from '../components/Mosaic.svelte'
  import { go } from '../lib/router.svelte'
  import { ask, askText } from '../lib/dialog.svelte'
  import { play, player, toggle } from '../lib/player.svelte'
  import Icon from '../components/Icon.svelte'
  import StationRow from '../components/StationRow.svelte'
  import { tint } from '../lib/art'
  import { stations as count, followers } from "../lib/text"
  import { t } from '../lib/i18n.svelte'

  type Kind = { kind: 'country'; code: string } | { kind: 'tag'; tag: string } | { kind: 'favorites' } | { kind: 'recent' } | { kind: 'playlist'; id: string } | { kind: 'pub'; id: string }
  let { src }: { src: Kind } = $props()

  let loaded = $state<Station[] | null>(null)
  let err = $state(false)
  let filter = $state('')
  let pub = $state<PubList | null | undefined>(undefined) // kito žmogaus viešas grojaraštis; null – nebėra

  $effect(() => {
    loaded = null
    err = false
    filter = ''
    const s = src
    pub = undefined
    if (s.kind === 'pub') getPublic(s.id).then((p) => (pub = p)).catch(() => (err = true))
    else if (s.kind === 'country') byCountry(s.code, 300).then((r) => (loaded = r)).catch(() => (err = true))
    else if (s.kind === 'tag') byTag(s.tag, 300).then((r) => (loaded = r)).catch(() => (err = true))
  })

  const pl = $derived(src.kind === 'playlist' ? lib.playlists.find((p) => p.id === src.id) : undefined)
  const stations = $derived(src.kind === 'favorites' ? lib.favorites : src.kind === 'recent' ? lib.recent : src.kind === 'playlist' ? pl?.stations || [] : src.kind === 'pub' ? pub?.stations || [] : loaded || [])
  let editing = $state(false)
  let newName = $state('')
  function startEdit() { newName = pl?.name || ''; editing = true }
  function saveName(e: SubmitEvent) { e.preventDefault(); if (pl) renamePlaylist(pl.id, newName); editing = false }
  async function remove() {
    const p = pl
    if (!p) return
    const yes = await ask({
      title: t(`Ištrinti „${p.name}“?`, `Delete “${p.name}”?`),
      text: t('Stotys liks kataloge ir mėgstamose – dings tik šis grojaraštis.', 'The stations stay in the catalogue and your Liked list – only this playlist is removed.'),
      ok: t('Ištrinti', 'Delete'),
    })
    if (yes) { deletePlaylist(p.id); go('#/library') }
  }
  // ---- vieši grojaraščiai
  const following = $derived(src.kind === 'pub' && isFollowing(src.id))
  async function needAccount(why: string): Promise<boolean> {
    if (account.email) return true
    if (await ask({ title: t('Reikia paskyros', 'Account needed'), text: why, ok: t('Prisijungti', 'Log in') })) go('#/login')
    return false
  }
  async function togglePublic() {
    const p = pl
    if (!p) return
    if (p.public) { setPublic(p.id, false); say(t('Grojaraštis dabar privatus – matai tik tu', 'Playlist is now private – only you can see it')); return }
    if (!(await needAccount(t('Viešus grojaraščius skelbia prisijungę klausytojai – kad būtų aišku, kieno jie.', 'Only logged-in listeners can publish playlists – so it’s clear whose they are.')))) return
    if (!account.name) {
      const name = await askText({
        title: t('Kaip tave vadinti?', 'What should we call you?'),
        text: t('Vardas bus rodomas prie tavo viešų grojaraščių. El. paštas niekam nerodomas.', 'This name is shown on your public playlists. Your email is never shown.'),
        ok: t('Paskelbti', 'Publish'), input: { placeholder: t('Pvz. Ed arba DnB mėgėjas', 'E.g. Ed or DnB fan'), max: 30 },
      })
      if (name === null) return
      try { await setDisplayName(name) } catch (e) { say((e as Error).message, 4000); return }
    }
    setPublic(p.id, true)
    say(t('Grojaraštis viešas – jį ras ir kiti klausytojai', 'Playlist is public – other listeners can find it now'))
  }
  async function toggleFollow() {
    if (src.kind !== 'pub' || !pub) return
    if (!following && !(await needAccount(t('Sekami grojaraščiai saugomi paskyroje – matysi juos bibliotekoje ir telefone.', 'Followed playlists are saved to your account – you’ll see them in your library and on your phone.')))) return
    const on = !following
    follow(src.id, on)
    pub.followers = Math.max(0, pub.followers + (on ? 1 : -1))
    say(on ? t('Pridėta į tavo biblioteką', 'Added to Your Library') : t('Nebesekama', 'Unfollowed'))
  }
  function sharePub() {
    const id = src.kind === 'pub' ? src.id : pl ? publicId(pl.id) : ''
    const name = src.kind === 'pub' ? pub?.name : pl?.name
    if (id) shareLink(publicUrl(id), `${name} – RadioZA`, t(`Grojaraštis „${name}“ RadioZA`, `“${name}” playlist on RadioZA`))
  }
  const shown = $derived(filter.trim() ? stations.filter((s) => s.name.toLowerCase().includes(filter.trim().toLowerCase())) : stations)
  const title = $derived(
    src.kind === 'country' ? countryName(src.code) : src.kind === 'tag' ? genreName(src.tag) : src.kind === 'favorites' ? t('Mėgstamos stotys', 'Liked stations') : src.kind === 'playlist' ? pl?.name || t('Grojaraštis', 'Playlist') : src.kind === 'pub' ? pub?.name || (pub === null ? t('Grojaraštis nerastas', 'Playlist not found') : '') : t('Neseniai klausytos', 'Recently played'),
  )
  const color = $derived(
    src.kind === 'favorites' ? '#7a3b2e' : src.kind === 'playlist' || src.kind === 'pub' ? tint(src.id, 30) : src.kind === 'recent' ? '#1f4d7a' : src.kind === 'tag' ? genreColor(src.tag) || tint(src.tag, 35) : tint(src.code, 32),
  )
  const label = $derived(src.kind === 'country' ? t('Šalis', 'Country') : src.kind === 'tag' ? t('Žanras', 'Genre') : src.kind === 'playlist' ? (pl?.public ? t('Viešas grojaraštis', 'Public playlist') : t('Privatus grojaraštis', 'Private playlist')) : src.kind === 'pub' ? t('Viešas grojaraštis', 'Public playlist') : t('Sąrašas', 'List'))
  const mine = $derived(!!player.station && stations.some((s) => s.uuid === player.station!.uuid))
  const on = $derived(mine && (player.state === 'playing' || player.state === 'loading'))
  const n = $derived(stations.length)

  function playAll() {
    if (mine) return toggle()
    if (shown.length) play(shown[0], shown)
  }
  function copy() {
    if (!shown.length) return
    const id = copyToPlaylist(title, shown)
    say(t(`Sukurtas grojaraštis „${title}“ (${count(shown.length)}) – pašalink, ko nereikia: ⋯ → „Pašalinti iš šio grojaraščio“`, `Created playlist “${title}” (${count(shown.length)}) – remove what you don’t need: ⋯ → “Remove from this playlist”`), 6000)
    go(`#/playlist/${id}`)
  }
  function shuffle() {
    if (shown.length) play(shown[Math.floor(Math.random() * shown.length)], shown)
  }
</script>

<div class="list" style="--c:{color}">
  <header>
    <div class="art">
      {#if src.kind === 'country'}<span class="flag">{flag(src.code)}</span>
      {:else if src.kind === 'favorites'}<Icon name="heart" size={72} filled />
      {:else if src.kind === 'recent'}<Icon name="clock" size={72} />
      {:else if src.kind === 'playlist' || src.kind === 'pub'}<Mosaic {stations} seed={src.id} radius={4} />
      {:else}<Icon name="radio" size={72} />{/if}
    </div>
    <div class="ht">
      <small>{label}</small>
      {#if editing}
        <form class="rn" onsubmit={saveName}><!-- svelte-ignore a11y_autofocus --><input bind:value={newName} maxlength="60" autofocus /><button>{t('Išsaugoti', 'Save')}</button></form>
      {:else}<h1 class:long={title.length > 14}>{title}</h1>{/if}
      {#if src.kind === 'pub'}
        <p>{#if pub}<b>{pub.author}</b> · {count(n)} · {followers(pub.followers)}{:else if pub === undefined && !err}{t('įkeliama…', 'loading…')}{/if}</p>
      {:else}
        <p>{src.kind === 'playlist' && pl?.public ? (account.name || t('Tu', 'You')) : 'RadioZA'} · {loaded === null && !['favorites', 'recent', 'playlist'].includes(src.kind) && !err ? t('įkeliama…', 'loading…') : `${count(n)}`}</p>
      {/if}
    </div>
  </header>

  <div class="bar">
    <button class="big" onclick={playAll} disabled={!shown.length} aria-label={on ? t('Pauzė', 'Pause') : t('Groti', 'Play')}><Icon name={on ? 'pause' : 'play'} size={26} /></button>
    <button class="sh" onclick={shuffle} disabled={!shown.length} aria-label={t('Atsitiktinė stotis', 'Random station')}><Icon name="shuffle" size={28} /></button>
    {#if pl}
      <button class="sh" onclick={startEdit} aria-label={t('Pervadinti', 'Rename')} title={t('Pervadinti', 'Rename')}><Icon name="pencil" size={22} /></button>
      <button class="sh" onclick={remove} aria-label={t('Ištrinti grojaraštį', 'Delete playlist')} title={t('Ištrinti grojaraštį', 'Delete playlist')}><Icon name="trash" size={22} /></button>
      <button class="pill" class:on={pl.public} onclick={togglePublic} aria-pressed={pl.public}
        title={pl.public ? t('Matomas visiems – paspausk, kad būtų privatus', 'Visible to everyone – click to make it private') : t('Dabar matai tik tu', 'Only you can see it now')}>
        <Icon name={pl.public ? 'globe' : 'eye'} size={16} />{pl.public ? t('Viešas', 'Public') : t('Padaryti viešą', 'Make public')}</button>
      {#if pl.public && publicId(pl.id)}<button class="sh" onclick={sharePub} aria-label={t('Dalintis grojaraščiu', 'Share playlist')} title={t('Dalintis grojaraščiu', 'Share playlist')}><Icon name="share" size={22} /></button>{/if}
    {/if}
    {#if src.kind === 'pub' && pub}
      {#if pub.mine}
        <a class="pill" href="#/playlist/{src.id.slice(src.id.indexOf('-') + 1)}"><Icon name="pencil" size={16} />{t('Tavo grojaraštis', 'Your playlist')}</a>
      {:else}
        <button class="pill" class:on={following} onclick={toggleFollow} aria-pressed={following}>
          <Icon name={following ? 'check' : 'plus'} size={16} />{following ? t('Sekama', 'Following') : t('Sekti', 'Follow')}</button>
      {/if}
      <button class="sh" onclick={sharePub} aria-label={t('Dalintis grojaraščiu', 'Share playlist')} title={t('Dalintis grojaraščiu', 'Share playlist')}><Icon name="share" size={22} /></button>
    {/if}
    {#if src.kind !== 'playlist' && n}
      <button class="pill" onclick={copy} disabled={!shown.length} title={t('Naujas grojaraštis su visomis šio sąrašo stotimis – paskui pašalink, ko nereikia', 'New playlist with every station in this list – then remove what you don’t need')}>
        <Icon name="plus" size={16} />{filter.trim() ? t(`Rastas – į grojaraštį (${shown.length})`, `Copy matches to playlist (${shown.length})`) : t('Kopijuoti į grojaraštį', 'Copy to playlist')}</button>
    {/if}
    {#if stations.length > 12}
      <label class="flt"><Icon name="search" size={16} /><input bind:value={filter} placeholder={t('Ieškoti sąraše', 'Search in list')} /></label>
    {/if}
  </div>

  <div class="rows">
    <div class="th" class:inpl={!!pl}><span>#</span><span>{t('Pavadinimas', 'Title')}</span><span>{t('Šalis', 'Country')}</span><span></span><span>{t('Kokybė', 'Quality')}</span></div>
    {#if err}<p class="dim">{t('Nepavyko įkelti – stočių katalogas nepasiekiamas.', 'Couldn’t load – the station catalogue is unavailable.')}</p>
    {:else if src.kind === 'favorites' && !n}<p class="dim">{t('Paspausk ♥ prie stoties – ji atsiras čia. Mėgstamos saugomos šioje naršyklėje.', 'Tap ♥ on a station and it’ll show up here. Liked stations are saved in this browser.')}</p>
    {:else if src.kind === 'recent' && !n}<p class="dim">{t('Čia bus stotys, kurių klausei.', 'Stations you’ve listened to will show up here.')}</p>
    {:else if src.kind === 'playlist' && !pl}<p class="dim">{t('Tokio grojaraščio nėra.', 'This playlist doesn’t exist.')}</p>
    {:else if src.kind === 'pub' && pub === null}
      <p class="dim">{t('Šis grojaraštis ištrintas arba autorius jį padarė privačiu.', 'This playlist was deleted or its author made it private.')}
        {#if following}<button class="link" onclick={() => follow(src.id, false)}>{t('Pašalinti iš bibliotekos', 'Remove from Your Library')}</button>{/if}</p>
    {:else if src.kind === 'pub' && pub === undefined}<p class="dim">{t('Įkeliama…', 'Loading…')}</p>
    {:else if src.kind === 'playlist' && !n}<p class="dim">{t('Grojaraštis tuščias – prie stoties paspausk ⋯ → „Pridėti į grojaraštį“.', 'This playlist is empty – tap ⋯ on a station → “Add to playlist”.')}</p>
    {:else}
      {#each shown as s, i (s.uuid)}<StationRow station={s} n={i + 1} list={shown} playlist={pl?.id || ''} />{/each}
    {/if}
  </div>
</div>

<style>
  .list { margin: -64px -12px 0; --h: color-mix(in srgb, var(--c) var(--wash), var(--panel)); }
  header { display: flex; align-items: flex-end; gap: 24px; padding: 88px 24px 24px; background: linear-gradient(180deg, var(--h), color-mix(in srgb, var(--h) 45%, var(--panel))); }
  .art { width: 232px; height: 232px; flex: none; display: grid; place-items: center; border-radius: 4px; box-shadow: 0 4px 60px var(--shadow);
         background: linear-gradient(135deg, color-mix(in srgb, var(--c) 70%, #fff), var(--c)); color: #fff; }
  .flag { font-size: 128px; line-height: 1; }
  .ht { min-width: 0; }
  small { font-size: 14px; font-weight: 700; }
  h1 { font-size: clamp(36px, 7vw, 88px); line-height: 1.05; margin: 6px 0 12px; letter-spacing: -.04em; font-weight: 900; overflow-wrap: anywhere; }
  h1.long { font-size: clamp(32px, 5vw, 64px); }
  p { margin: 0; font-size: 14px; color: color-mix(in srgb, var(--text) 85%, transparent); }
  .bar { display: flex; align-items: center; gap: 24px; padding: 24px; background: linear-gradient(180deg, color-mix(in srgb, var(--h) 30%, var(--panel)), transparent 232px); }
  .big { width: 56px; height: 56px; border-radius: 50%; background: var(--accent); color: #000; display: grid; place-items: center; transition: transform .1s; }
  .big:hover:not(:disabled) { transform: scale(1.05); }
  .sh { color: var(--dim); } .sh:hover { color: var(--text); }
  .pill { display: inline-flex; align-items: center; gap: 7px; border: 1px solid var(--outline); border-radius: 999px; padding: 7px 14px; font-weight: 700; font-size: 14px; color: var(--text); }
  .pill:hover { border-color: var(--text); transform: scale(1.03); }
  .pill.on { border-color: var(--accent); color: var(--accent-text); }
  .link { color: var(--accent-text); text-decoration: underline; margin-left: 6px; }
  .art :global(.mo) { width: 100%; height: 100%; }
  button:disabled { opacity: .4; }
  .flt { margin-left: auto; display: flex; align-items: center; gap: 8px; background: color-mix(in srgb, var(--text) 10%, transparent); border-radius: 4px; padding: 0 10px; height: 34px; color: var(--dim); }
  .flt input { background: none; border: 0; outline: 0; color: var(--text); font: inherit; font-size: 14px; width: 150px; }
  .rows { padding: 0 12px 24px; }
  .rn { display: flex; gap: 8px; margin: 8px 0 12px; }
  .rn input { font: inherit; font-size: 28px; font-weight: 800; background: color-mix(in srgb, var(--bg) 30%, transparent); color: var(--text); border: 1px solid var(--text); border-radius: 6px; padding: 4px 10px; min-width: 0; flex: 1; }
  .rn button { background: var(--btn); color: var(--on-btn); font-weight: 700; border-radius: 999px; padding: 0 18px; }
  .th { display: grid; grid-template-columns: 32px minmax(0, 1fr) minmax(0, .6fr) 68px 72px; gap: 12px; padding: 0 12px 8px; margin-bottom: 12px;
        border-bottom: 1px solid var(--line); color: var(--dim); font-size: 14px; }
  .th.inpl { grid-template-columns: 32px minmax(0, 1fr) minmax(0, .6fr) 96px 72px; }
  .th span:first-child { text-align: center; } .th span:last-child { text-align: right; }
  .dim { color: var(--dim); padding: 8px 12px; }
  @media (max-width: 760px) {
    .list { margin: -8px -16px 0; }
    header { flex-direction: column; align-items: flex-start; gap: 16px; padding: 24px 16px 16px; }
    .art { width: 180px; height: 180px; align-self: center; }
    .flag { font-size: 100px; }
    h1, h1.long { font-size: 28px; margin: 4px 0 6px; }
    .bar { padding: 8px 16px 16px; flex-wrap: wrap; gap: 16px; }
    .big { order: 3; margin-left: auto; }
    .flt { order: 1; margin: 0; flex: 1 1 100%; }
    .flt input { width: 100%; }
    .rows { padding: 0 16px 24px; }
    .th { display: none; }
  }
</style>
