<script lang="ts">
  import { byCountry, byTag, radiozaTop, top, type Station } from '../lib/api'
  import { tint } from '../lib/art'
  import { countryName, homeCountry } from '../lib/countries'
  import { lib } from '../lib/library.svelte'
  import { play, player, toggle } from '../lib/player.svelte'
  import Cover from '../components/Cover.svelte'
  import Icon from '../components/Icon.svelte'
  import ThemeSwitch from '../components/ThemeSwitch.svelte'
  import Shelf from '../components/Shelf.svelte'
  import Eq from '../components/Eq.svelte'
  import { account } from '../lib/library.svelte'
  import { SUPPORT_URL } from '../lib/support'
  import Card from '../components/Card.svelte'
  import PubCard from '../components/PubCard.svelte'
  import { listPublic, type PubList } from '../lib/public.svelte'
  import { t } from '../lib/i18n.svelte'

  const h = new Date().getHours()
  const hello = $derived(h < 5 ? t('Labos nakties', 'Good night') : h < 11 ? t('Labas rytas', 'Good morning') : h < 17 ? t('Laba diena', 'Good afternoon') : h < 22 ? t('Labas vakaras', 'Good evening') : t('Labos nakties', 'Good night'))
  const home = homeCountry()
  const android = /Android/i.test(navigator.userAgent)

  // key – duomenų raktas (nepriklauso nuo kalbos), title() – rodomas pavadinimas pasirinkta kalba
  type Row = { key: string; title: () => string; href: string; load: () => Promise<Station[]> }
  const rows: Row[] = [
    { key: 'rztop', title: () => t('Populiariausios RadioZA šią savaitę', 'Top on RadioZA this week'), href: '#/top/week', load: () => radiozaTop('week', 20).then((r) => r.ranked.map((x) => x.station)).catch(() => []) },
    { key: 'lt', title: () => t('Lietuvos radijas', 'Lithuanian radio'), href: '#/country/LT', load: () => byCountry('LT') },
    ...(home !== 'LT' ? [{ key: 'home', title: () => t(`Populiaru: ${countryName(home)}`, `Popular in ${countryName(home)}`), href: `#/country/${home}`, load: () => byCountry(home) }] : []),
    { key: 'world', title: () => t('Populiariausios pasaulyje', 'Top worldwide'), href: '', load: () => top(60) },
    { key: 'pop', title: () => 'Pop', href: '#/tag/pop', load: () => byTag('pop') },
    { key: 'rock', title: () => t('Rokas', 'Rock'), href: '#/tag/rock', load: () => byTag('rock') },
    { key: 'dance', title: () => t('Šokių ir elektroninė', 'Dance & electronic'), href: '#/tag/dance', load: () => byTag('dance') },
    { key: 'jazz', title: () => t('Džiazas', 'Jazz'), href: '#/tag/jazz', load: () => byTag('jazz') },
    { key: 'news', title: () => t('Žinios ir pokalbiai', 'News & talk'), href: '#/tag/news', load: () => byTag('news') },
  ]
  let data = $state<Record<string, Station[]>>({})
  let failed = $state(false)
  let pub = $state<PubList[]>([])
  listPublic('', 20).then((l) => (pub = l)).catch(() => {})
  for (const r of rows)
    r.load().then((s) => (data[r.key] = s)).catch(() => { data[r.key] = []; failed = true })

  const quick = $derived.by(() => {
    const seen = new Set<string>()
    return [...lib.recent, ...lib.favorites, ...(data.lt || [])].filter((s) => !seen.has(s.uuid) && !!seen.add(s.uuid)).slice(0, 8)
  })
  const shade = $derived(player.station ? tint(player.station.name, 26) : '#2a2f4a')
</script>

<div class="home" style="--shade:{shade}">
  <div class="hd"><h1>{hello}</h1>
    <span class="m-top"><ThemeSwitch />
      {#if account.email}<a class="m-acc" href="#/library" aria-label={t('Paskyra', 'Account')}>{account.email[0].toUpperCase()}</a>
      {:else if account.checked}<a class="m-login" href="#/login">{t('Prisijungti', 'Log in')}</a>{/if}
    </span>
  </div>

  {#if android}
    <a class="banner" href="#/android">
      <Icon name="phone" size={22} />
      <span><b>{t('RadioZA Android programa', 'RadioZA Android app')}</b><small>{t('Groja ir užrakinus ekraną, veikia Android Auto', 'Keeps playing with the screen locked, works with Android Auto')}</small></span>
      <Icon name="download" size={20} />
    </a>
  {/if}

  <div class="quick">
    {#each quick as s (s.uuid)}
      {@const active = player.station?.uuid === s.uuid}
      {@const on = active && (player.state === 'playing' || player.state === 'loading')}
      <button class="q" class:active onclick={() => (active ? toggle() : play(s, quick))}>
        <Cover station={s} size={56} radius={0} />
        <span class="qn">{s.name}</span>
        {#if on}<span class="qeq"><Eq /></span>{/if}
        <span class="qp"><Icon name={on ? 'pause' : 'play'} size={18} /></span>
      </button>
    {/each}
  </div>

  {#if lib.favorites.length}
    <Shelf title={t('Tavo mėgstamos', 'Your liked stations')} href="#/favorites" items={lib.favorites}>
      {#snippet card(s)}<Card station={s} list={lib.favorites} />{/snippet}
    </Shelf>
  {/if}
  {#each rows as r, i (r.key)}
    <Shelf title={r.title()} href={r.href} items={data[r.key] || []} loading={!(r.key in data)}>
      {#snippet card(s)}<Card station={s} list={data[r.key]} />{/snippet}
    </Shelf>
    {#if i === 0}
      <Shelf title={t('Klausytojų grojaraščiai', 'Listener playlists')} href="#/playlists" items={pub}>
        {#snippet card(p)}<PubCard {p} />{/snippet}
      </Shelf>
    {/if}
  {/each}
  {#if failed}<p class="note">{t('Dalies sąrašų nepavyko įkelti – stočių katalogas (Radio Browser) šiuo metu nepasiekiamas.', 'Some lists couldn’t be loaded – the station catalogue (Radio Browser) is unavailable right now.')}</p>{/if}
  <a class="support" href={SUPPORT_URL} target="_blank" rel="noopener">
    <span class="cup"><Icon name="coffee" size={22} /></span>
    <span class="st"><b>{t('Patinka RadioZA? Nupirk kavą', 'Enjoying RadioZA? Buy me a coffee')}</b><small>{t('Programa nemokama ir be reklamų – kava padeda išlaikyti serverį.', 'The app is free and ad-free – coffee helps keep the server running.')}</small></span>
    <span class="go">{t('Paremti', 'Support')}</span>
  </a>
  <p class="foot">{t('Stočių katalogas –', 'Station catalogue –')} <a href="https://www.radio-browser.info/" target="_blank" rel="noopener">Radio Browser</a>. {t('Radijo stočių turinys priklauso jų savininkams.', 'Station content belongs to its owners.')}</p>
</div>

<style>
  .home { padding: 64px 12px 24px; background: linear-gradient(180deg, color-mix(in srgb, var(--shade) var(--wash), var(--panel)) 0, transparent 330px); transition: background 1s; margin: -64px -12px 0; padding-left: 24px; padding-right: 24px; }
  h1 { font-size: 32px; margin: 16px 12px 20px; letter-spacing: -.03em; }
  .hd { display: flex; align-items: center; justify-content: space-between; }
  .m-top, .m-acc, .m-login { display: none; }
  .banner { display: flex; align-items: center; gap: 14px; margin: 0 12px 20px; padding: 14px 16px; border-radius: 8px; background: var(--accent); color: #000; }
  .banner span { flex: 1; display: flex; flex-direction: column; }
  .banner small { font-size: 13px; }
  .quick { display: grid; grid-template-columns: repeat(auto-fill, minmax(260px, 1fr)); gap: 8px; margin: 0 12px 32px; }
  .q { position: relative; display: flex; align-items: center; gap: 12px; background: color-mix(in srgb, var(--text) 8%, transparent); border-radius: 4px; overflow: hidden;
       text-align: left; transition: background .2s; height: 56px; padding-right: 12px; }
  .q:hover { background: color-mix(in srgb, var(--text) 18%, transparent); }
  .qn { flex: 1; font-weight: 700; font-size: 14px; display: -webkit-box; -webkit-line-clamp: 2; line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
  .active .qn { color: var(--accent-text); }
  .qp { width: 32px; height: 32px; border-radius: 50%; background: var(--accent); color: #000; display: grid; place-items: center; flex: none;
        opacity: 0; transition: opacity .2s; box-shadow: 0 8px 8px rgba(0, 0, 0, .3); }
  .q:hover .qp { opacity: 1; }
  .q:hover .qeq { display: none; }
  .support { display: flex; align-items: center; gap: 14px; margin: 24px 12px 8px; padding: 14px 16px; border-radius: 8px; background: var(--card); transition: background .2s; }
  .support:hover { background: var(--hover); }
  .support .cup { width: 42px; height: 42px; border-radius: 50%; background: var(--accent); color: #000; display: grid; place-items: center; flex: none; }
  .st { flex: 1; display: flex; flex-direction: column; min-width: 0; }
  .st small { color: var(--dim); font-size: 13px; }
  .go { background: var(--btn); color: var(--on-btn); font-weight: 700; font-size: 14px; padding: 8px 18px; border-radius: 999px; flex: none; }
  .support:hover .go { transform: scale(1.04); }
  .note, .foot { color: var(--dim); font-size: 13px; margin: 8px 12px; }
  .foot a { text-decoration: underline; }
  @media (max-width: 760px) {
    .home { margin: 0 -16px; padding: 8px 16px 24px; }
    h1 { font-size: 24px; margin: 8px 0 16px; }
    .m-top { display: flex; align-items: center; gap: 10px; }
    .m-acc { display: grid; place-items: center; width: 32px; height: 32px; border-radius: 50%; background: var(--accent); color: #000; font-weight: 800; }
    .m-login { display: block; background: var(--btn); color: var(--on-btn); font-weight: 700; font-size: 13px; padding: 7px 14px; border-radius: 999px; }
    .banner { margin: 0 0 16px; }
    .quick { grid-template-columns: 1fr 1fr; margin: 0 0 28px; }
    .q { height: 48px; gap: 8px; padding-right: 6px; }
    .q :global(.cover) { width: 48px !important; height: 48px !important; }
    .qn { font-size: 12px; }
    .qp { display: none; }
    .note, .foot { margin: 8px 0; }
    .support { margin: 20px 0 8px; gap: 12px; padding: 12px; }
    .go { display: none; }
  }
</style>
