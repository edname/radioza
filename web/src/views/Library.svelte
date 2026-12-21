<script lang="ts">
  import { account, createPlaylist, lib, signOut } from '../lib/library.svelte'
  import { go } from '../lib/router.svelte'
  import Icon from '../components/Icon.svelte'
  import { stations } from "../lib/text"
  import StationRow from '../components/StationRow.svelte'
  import Mosaic from '../components/Mosaic.svelte'
  import { briefs, ensureBriefs } from '../lib/public.svelte'
  import { t } from '../lib/i18n.svelte'
  import LangSwitch from '../components/LangSwitch.svelte'
  import ThemeSwitch from '../components/ThemeSwitch.svelte'

  $effect(() => ensureBriefs(lib.follows))
</script>

<div class="libv">
  <h1>{t('Tavo biblioteka', 'Your Library')}</h1>
  <div class="accbox">
    {#if account.email}
      <span class="av">{account.email[0].toUpperCase()}</span>
      <span class="who"><b>{account.email}</b><small>{account.error || (account.syncing ? t('Sinchronizuojama…', 'Syncing…') : t('Sinchronizuota su paskyra', 'Synced with your account'))}</small></span>
      <button class="out" onclick={signOut}>{t('Atsijungti', 'Log out')}</button>
    {:else if account.checked}
      <span class="who"><b>{t('Išsaugok savo radiją', 'Save your radio')}</b><small>{t('Su paskyra mėgstamos ir grojaraščiai tie patys naršyklėje ir telefone.', 'With an account, your liked stations and playlists are the same in the browser and on your phone.')}</small></span>
      <span class="btns"><a class="login" href="#/login">{t('Prisijungti', 'Log in')}</a><a class="reg" href="#/register">{t('Registruotis', 'Sign up')}</a></span>
    {/if}
  </div>
  <a class="item" href="#/favorites"><span class="sq fav"><Icon name="heart" size={26} filled /></span>
    <span><b>{t('Mėgstamos stotys', 'Liked stations')}</b><small>{t('Sąrašas', 'List')} · {stations(lib.favorites.length)}</small></span></a>
  <a class="item" href="#/recent"><span class="sq rec"><Icon name="clock" size={26} /></span>
    <span><b>{t('Neseniai klausytos', 'Recently played')}</b><small>{t('Sąrašas', 'List')} · {stations(lib.recent.length)}</small></span></a>
  {#each lib.playlists as p (p.id)}
    <a class="item" href="#/playlist/{p.id}"><span class="sq pl">{#if p.stations.length}<Mosaic stations={p.stations} seed={p.id} radius={4} />{:else}<Icon name="list" size={26} />{/if}</span>
      <span><b>{p.name}</b><small>{p.public ? t('Viešas grojaraštis', 'Public playlist') : t('Grojaraštis', 'Playlist')} · {stations(p.stations.length)}</small></span></a>
  {/each}
  {#each lib.follows as id (id)}
    {@const b = briefs[id]}
    <a class="item" href="#/p/{id}"><span class="sq pl"><Icon name="list" size={26} /></span>
      <span><b>{b?.name || t('Grojaraštis', 'Playlist')}</b><small>{b?.gone ? t('Nebeprieinamas', 'No longer available') : `${t('Grojaraštis', 'Playlist')} · ${b?.author || '…'}`}</small></span></a>
  {/each}
  <a class="item" href="#/playlists"><span class="sq pl"><Icon name="globe" size={26} /></span>
    <span><b>{t('Klausytojų grojaraščiai', 'Listener playlists')}</b><small>{t('Rask ir sek kitų grojaraščius', 'Find and follow other people’s playlists')}</small></span></a>
  <button class="item new" onclick={() => go(`#/playlist/${createPlaylist()}`)}><span class="sq pl"><Icon name="plus" size={26} /></span>
    <span><b>{t('Naujas grojaraštis', 'New playlist')}</b></span></button>
  {#if lib.favorites.length}
    <h2>{t('Mėgstamos', 'Liked')}</h2>
    {#each lib.favorites as s, i (s.uuid)}<StationRow station={s} n={i + 1} list={lib.favorites} />{/each}
  {/if}
  <p class="note">{account.email ? t('Biblioteka saugoma paskyroje – prisijunk su ja ir', 'Your library is saved to your account – log in with it in the') : t('Be paskyros mėgstamos saugomos tik šioje naršyklėje. Telefone patogiausia –', 'Without an account, liked stations are saved only in this browser. On your phone, the best option is the')}
    <a href="#/android">{t('Android programa', 'Android app')}</a>.</p>
  <p class="links"><a href="/privatumas/">{t('Privatumo politika', 'Privacy policy')}</a>{#if account.email} · <a href="#/istrinti-paskyra">{t('Ištrinti paskyrą', 'Delete account')}</a>{/if}</p>
  <div class="lang"><span>{t('Kalba', 'Language')}</span><LangSwitch /></div>
  <div class="lang"><span>{t('Tema', 'Theme')}</span><ThemeSwitch text /></div>
</div>

<style>
  .libv { padding: 8px 12px 24px; }
  h1 { font-size: 28px; margin: 8px 0 16px; letter-spacing: -.02em; }
  h2 { font-size: 20px; margin: 24px 0 8px; }
  .item { display: flex; align-items: center; gap: 14px; padding: 8px 0; }
  .item span:last-child { display: flex; flex-direction: column; }
  .item small { color: var(--dim); font-size: 14px; }
  .sq { width: 64px; height: 64px; border-radius: 4px; display: grid; place-items: center; color: #fff; }
  .fav { background: linear-gradient(135deg, #ff7a45, #b0306a); }
  .rec { background: linear-gradient(135deg, #2a5bd7, #18a0a0); }
  .pl { background: var(--active); color: var(--dim); overflow: hidden; }
  .pl :global(.mo) { width: 100%; height: 100%; }
  .new { width: 100%; text-align: left; }
  .accbox { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; background: var(--card); border-radius: 8px; padding: 14px; margin-bottom: 12px; }
  .av { width: 44px; height: 44px; border-radius: 50%; background: var(--accent); color: #000; font-weight: 800; font-size: 18px; display: grid; place-items: center; flex: none; }
  .who { flex: 1; min-width: 180px; display: flex; flex-direction: column; }
  .who b { word-break: break-all; }
  .who small { color: var(--dim); font-size: 13px; }
  .links { color: var(--faint); font-size: 13px; }
  .links a { color: var(--dim); text-decoration: underline; }
  .lang { display: flex; align-items: center; gap: 10px; color: var(--faint); font-size: 13px; margin-top: 4px; }
  .out { border: 1px solid var(--outline); border-radius: 999px; padding: 8px 16px; font-weight: 700; font-size: 14px; }
  .btns { display: flex; gap: 8px; }
  .login { background: var(--btn); color: var(--on-btn); font-weight: 700; padding: 10px 20px; border-radius: 999px; font-size: 14px; }
  .reg { border: 1px solid var(--outline); font-weight: 700; padding: 9px 18px; border-radius: 999px; font-size: 14px; }
  .note { color: var(--dim); font-size: 14px; margin-top: 24px; }
  .note a { color: var(--accent-text); }
  @media (max-width: 760px) { .libv { padding: 8px 0 24px; } }
</style>
