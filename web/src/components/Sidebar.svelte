<script lang="ts">
  import { createPlaylist, lib } from '../lib/library.svelte'
  import { go } from '../lib/router.svelte'
  import { router } from '../lib/router.svelte'
  import Icon from './Icon.svelte'
  import { stations } from "../lib/text"
  import { SOURCE_URL, SUPPORT_URL } from '../lib/support'
  import { briefs, ensureBriefs } from '../lib/public.svelte'
  import Mosaic from './Mosaic.svelte'
  import LangSwitch from './LangSwitch.svelte'
  import { t } from '../lib/i18n.svelte'

  $effect(() => ensureBriefs(lib.follows))

  const r = $derived(router.route.name)
  const searchActive = $derived(['search', 'country', 'tag'].includes(r))
</script>

<nav class="side">
  <div class="box top">
    <a class="logo" href="#/" aria-label={t('RadioZA pradžia', 'RadioZA home')}>
      <span class="mark"><Icon name="globe" size={20} /></span><b>Radio<span>ZA</span></b>
    </a>
    <a class="nav" class:on={r === 'home'} href="#/"><Icon name="home" size={24} stroke={r === 'home' ? 2.6 : 2} />{t('Pradžia', 'Home')}</a>
    <a class="nav" class:on={searchActive} href="#/search"><Icon name="search" size={24} stroke={searchActive ? 2.8 : 2} />{t('Paieška', 'Search')}</a>
    <a class="nav" class:on={r === 'top'} href="#/top/week"><Icon name="trending" size={24} stroke={r === 'top' ? 2.8 : 2} />{t('Populiariausios', 'Top stations')}</a>
    <a class="nav" class:on={r === 'playlists'} href="#/playlists"><Icon name="list" size={24} stroke={r === 'playlists' ? 2.8 : 2} />{t('Grojaraščiai', 'Playlists')}</a>
  </div>
  <div class="box lib">
    <div class="libh">
      <a class="nav" class:on={r === 'library'} href="#/library"><Icon name="library" size={24} />{t('Tavo biblioteka', 'Your Library')}</a>
      <button class="add" onclick={() => go(`#/playlist/${createPlaylist()}`)} aria-label={t('Naujas grojaraštis', 'New playlist')} title={t('Naujas grojaraštis', 'New playlist')}><Icon name="plus" size={18} /></button>
    </div>
    <div class="list">
      <a class="item" class:sel={r === 'favorites'} href="#/favorites">
        <span class="sq fav"><Icon name="heart" size={20} filled /></span>
        <span class="t"><b>{t('Mėgstamos stotys', 'Liked stations')}</b><small>{t('Sąrašas', 'List')} · {stations(lib.favorites.length)}</small></span>
      </a>
      <a class="item" class:sel={r === 'recent'} href="#/recent">
        <span class="sq rec"><Icon name="clock" size={20} /></span>
        <span class="t"><b>{t('Neseniai klausytos', 'Recently played')}</b><small>{t('Sąrašas', 'List')} · {stations(lib.recent.length)}</small></span>
      </a>
      {#each lib.playlists as p (p.id)}
        <a class="item" class:sel={r === 'playlist' && router.route.name === 'playlist' && router.route.id === p.id} href="#/playlist/{p.id}">
          <span class="sq pl">{#if p.stations.length}<Mosaic stations={p.stations} seed={p.id} radius={4} />{:else}<Icon name="list" size={20} />{/if}</span>
          <span class="t"><b>{p.name}</b><small>{p.public ? t('Viešas grojaraštis', 'Public playlist') : t('Grojaraštis', 'Playlist')} · {stations(p.stations.length)}</small></span>
        </a>
      {/each}
      {#each lib.follows as id (id)}
        {@const b = briefs[id]}
        <a class="item" class:sel={router.route.name === 'pub' && router.route.id === id} href="#/p/{id}">
          <span class="sq pl"><Icon name="list" size={20} /></span>
          <span class="t"><b>{b?.name || t('Grojaraštis', 'Playlist')}</b><small>{b?.gone ? t('Nebeprieinamas', 'No longer available') : `${t('Grojaraštis', 'Playlist')} · ${b?.author || '…'}`}</small></span>
        </a>
      {/each}
    </div>
    <div class="foot">
      <a class="app" href="#/android"><Icon name="phone" size={18} />{t('Android programa', 'Android app')}</a>
      <a class="app cup" href={SUPPORT_URL} target="_blank" rel="noopener" aria-label={t('Paremti RadioZA (Buy Me a Coffee)', 'Support RadioZA (Buy Me a Coffee)')}><Icon name="coffee" size={18} />{t('Paremti', 'Support')}</a>
    </div>
    <div class="sub"><a class="priv" href="/privatumas/">{t('Privatumas', 'Privacy')}</a><a class="priv" href={SOURCE_URL} target="_blank" rel="noopener">{t('Kodas', 'Source')}</a><LangSwitch /></div>
  </div>
</nav>

<style>
  .side { display: flex; flex-direction: column; gap: 8px; min-height: 0; }
  .box { background: var(--panel); border-radius: 8px; padding: 8px 12px; }
  .top { padding: 16px 12px 8px; }
  .logo { display: flex; align-items: center; gap: 10px; padding: 0 12px 14px; font-size: 22px; letter-spacing: -.03em; }
  .logo b span { color: var(--accent-text); }
  .mark { width: 32px; height: 32px; border-radius: 8px; background: #1f4fd1; display: grid; place-items: center; color: #fff; }
  .nav { display: flex; align-items: center; gap: 18px; padding: 8px 12px; color: var(--dim); font-weight: 700; transition: color .2s; }
  .nav:hover, .nav.on { color: var(--text); }
  .lib { flex: 1; display: flex; flex-direction: column; min-height: 0; }
  .libh { display: flex; align-items: center; justify-content: space-between; padding: 4px 0; }
  .add { width: 32px; height: 32px; border-radius: 50%; color: var(--dim); display: grid; place-items: center; }
  .add:hover { background: var(--hover); color: var(--text); }
  .pl { background: var(--active); color: var(--dim); overflow: hidden; }
  .pl :global(.mo) { width: 100%; height: 100%; }
  .list { flex: 1; overflow-y: auto; margin: 0 -4px; padding: 0 4px; }
  .item { display: flex; align-items: center; gap: 12px; padding: 8px; border-radius: 6px; }
  .item:hover { background: var(--hover); }
  .item.sel { background: var(--active); }
  .sq { width: 48px; height: 48px; border-radius: 4px; display: grid; place-items: center; flex: none; }
  .fav { background: linear-gradient(135deg, #ff7a45, #b0306a); color: #fff; }
  .rec { background: linear-gradient(135deg, #2a5bd7, #18a0a0); color: #fff; }
  .t { display: flex; flex-direction: column; min-width: 0; }
  .t b { font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .t small { color: var(--dim); font-size: 14px; }
  .foot { display: flex; justify-content: space-between; border-top: 1px solid var(--line); margin-top: 6px; }
  .app { display: flex; align-items: center; gap: 10px; color: var(--dim); font-size: 14px; font-weight: 700; padding: 12px; }
  .app:hover { color: var(--text); }
  .cup:hover { color: var(--accent-text); }
  .sub { display: flex; align-items: center; justify-content: space-between; padding: 0 6px 6px 12px; }
  .priv { display: block; color: var(--faint); font-size: 12px; }
  .priv:hover { color: var(--dim); text-decoration: underline; }
</style>
