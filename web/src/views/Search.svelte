<script lang="ts">
  import { untrack } from 'svelte'
  import { countries, search, type Country, type Station } from '../lib/api'
  import { countryName, flag } from '../lib/countries'
  import { GENRES, genreName } from '../lib/genres'
  import { t } from '../lib/i18n.svelte'
  import Icon from '../components/Icon.svelte'
  import StationRow from '../components/StationRow.svelte'
  import PubCard from '../components/PubCard.svelte'
  import { listPublic, type PubList } from '../lib/public.svelte'

  let { q: initial }: { q: string } = $props()
  let q = $state(untrack(() => initial))
  let results = $state<Station[] | null>(null)
  let busy = $state(false)
  let err = $state('')
  let all = $state<Country[]>([])
  let showAll = $state(false)
  let pubs = $state<PubList[]>([])
  let timer = 0
  let seq = 0

  countries().then((c) => (all = c)).catch(() => {})

  async function run(text: string) {
    const my = ++seq
    const s = text.trim()
    history.replaceState(null, '', s ? `#/search?q=${encodeURIComponent(s)}` : '#/search')
    if (s.length < 2) { results = null; pubs = []; busy = false; return }
    listPublic(s, 12).then((l) => { if (my === seq) pubs = l }).catch(() => {})
    busy = true
    err = ''
    try {
      const r = await search(s)
      if (my === seq) results = r
    } catch {
      if (my === seq) err = t('Paieška nepavyko – stočių katalogas nepasiekiamas.', 'Search failed – the station catalogue is unavailable.')
    } finally {
      if (my === seq) busy = false
    }
  }
  $effect(() => { if (initial) run(initial) })

  function input() {
    clearTimeout(timer)
    timer = window.setTimeout(() => run(q), 300)
  }

  const shown = $derived(showAll ? all : all.slice(0, 24))
  const lc = (s: string) => s.toLowerCase()
  const matchGenres = $derived(q.trim().length >= 2 ? GENRES.filter((g) => lc(g.name).includes(lc(q.trim())) || lc(g.en).includes(lc(q.trim())) || g.tag.includes(lc(q.trim()))) : [])
  const matchCountries = $derived(q.trim().length >= 2 ? all.filter((c) => lc(countryName(c.code)).startsWith(lc(q.trim()))).slice(0, 6) : [])
</script>

<div class="search">
  <label class="box">
    <Icon name="search" size={22} />
    <!-- svelte-ignore a11y_autofocus -->
    <input bind:value={q} oninput={input} placeholder={t('Ką nori klausytis? Stotis, žanras, šalis', 'What do you want to listen to? Station, genre, country')} autofocus={!initial} enterkeyhint="search" />
    {#if q}<button onclick={() => { q = ''; run('') }} aria-label={t('Išvalyti', 'Clear')}><Icon name="x" size={20} /></button>{/if}
  </label>

  {#if results !== null || busy}
    {#if matchGenres.length || matchCountries.length}
      <div class="chips">
        {#each matchCountries as c}<a href="#/country/{c.code}">{flag(c.code)} {countryName(c.code)}</a>{/each}
        {#each matchGenres as g}<a href="#/tag/{g.tag}" style="background:{g.color};color:#fff">{genreName(g.tag)}</a>{/each}
      </div>
    {/if}
    {#if pubs.length}
      <h2>{t('Grojaraščiai', 'Playlists')}</h2>
      <div class="pubs">{#each pubs.slice(0, 6) as p (p.id)}<PubCard {p} />{/each}</div>
    {/if}
    <h2>{t('Stotys', 'Stations')}</h2>
    {#if err}<p class="dim">{err}</p>
    {:else if busy && !results}<p class="dim">{t('Ieškoma…', 'Searching…')}</p>
    {:else if results && !results.length}<p class="dim">{t(`Nieko nerasta pagal „${q}“.`, `Nothing found for “${q}”.`)}</p>
    {:else if results}
      <div class="rows">{#each results as s, i (s.uuid)}<StationRow station={s} n={i + 1} list={results} />{/each}</div>
    {/if}
  {:else}
    <h2>{t('Naršyti žanrus', 'Browse genres')}</h2>
    <div class="tiles">
      <a class="tile" href="#/top/week" style="background:linear-gradient(135deg,#ff7a45,#7a1f5c)"><span>{t('Populiariausios RadioZA', 'Top on RadioZA')}</span><i>↗</i></a>
      <a class="tile" href="#/playlists" style="background:linear-gradient(135deg,#2a5bd7,#6b2fb3)"><span>{t('Klausytojų grojaraščiai', 'Listener playlists')}</span><i>≡</i></a>
      {#each GENRES as g}<a class="tile" href="#/tag/{g.tag}" style="background:{g.color}"><span>{genreName(g.tag)}</span><i>♪</i></a>{/each}
    </div>
    <h2>{t('Šalys', 'Countries')}</h2>
    <div class="countries">
      {#each shown as c (c.code)}
        <a class="c" href="#/country/{c.code}"><span class="f">{flag(c.code)}</span><span class="cn">{countryName(c.code)}</span><small>{c.count}</small></a>
      {/each}
    </div>
    {#if all.length > 24}<button class="more" onclick={() => (showAll = !showAll)}>{showAll ? t('Rodyti mažiau', 'Show less') : t(`Visos šalys (${all.length})`, `All countries (${all.length})`)}</button>{/if}
  {/if}
</div>

<style>
  .search { padding: 8px 12px 24px; }
  .box { display: flex; align-items: center; gap: 12px; max-width: 480px; background: var(--field); border-radius: 500px; padding: 0 16px; height: 48px;
         color: var(--dim); border: 1px solid transparent; transition: border .2s, background .2s; }
  .box:hover { background: var(--hover); border-color: var(--active); }
  .box:focus-within { border-color: var(--text); color: var(--text); }
  input { flex: 1; min-width: 0; background: none; border: 0; outline: 0; color: var(--text); font: inherit; font-size: 16px; }
  input::placeholder { color: #8a8a8a; }
  h2 { font-size: 24px; margin: 28px 0 14px; letter-spacing: -.02em; }
  .dim { color: var(--dim); }
  .chips { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 20px; }
  .chips a { padding: 8px 14px; border-radius: 999px; background: var(--active); font-size: 14px; font-weight: 700; }
  .chips a:hover { filter: brightness(1.15); }
  .rows { margin: 0 -12px; }
  .pubs { display: grid; grid-template-columns: repeat(auto-fill, minmax(150px, 1fr)); margin: 0 -12px; }
  .tiles { display: grid; grid-template-columns: repeat(auto-fill, minmax(180px, 1fr)); gap: 16px; }
  .tile { position: relative; aspect-ratio: 1.6; border-radius: 8px; overflow: hidden; padding: 14px; color: #fff; font-size: 22px; font-weight: 800; letter-spacing: -.02em; }
  .tile i { position: absolute; right: -6px; bottom: -14px; font-size: 72px; font-style: normal; transform: rotate(25deg); opacity: .35; }
  .tile:hover { filter: brightness(1.1); }
  .countries { display: grid; grid-template-columns: repeat(auto-fill, minmax(200px, 1fr)); gap: 8px; }
  .c { display: flex; align-items: center; gap: 12px; padding: 10px 12px; border-radius: 6px; background: var(--card); }
  .c:hover { background: var(--hover); }
  .f { font-size: 26px; line-height: 1; }
  .cn { flex: 1; font-weight: 700; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .c small { color: var(--dim); }
  .more { margin-top: 16px; padding: 10px 18px; border: 1px solid var(--outline); border-radius: 999px; font-weight: 700; font-size: 14px; }
  .more:hover { border-color: var(--text); }
  @media (max-width: 760px) {
    .search { padding: 8px 0 24px; }
    .box { max-width: none; border-radius: 6px; background: var(--msearch); color: var(--on-msearch); }
    .box:focus-within { border-color: transparent; color: var(--on-msearch); }
    input { color: var(--on-msearch); }
    h2 { font-size: 18px; margin: 24px 0 12px; }
    .rows { margin: 0; }
    .tiles { grid-template-columns: 1fr 1fr; gap: 12px; }
    .tile { font-size: 17px; }
    .countries { grid-template-columns: 1fr 1fr; }
  }
</style>
