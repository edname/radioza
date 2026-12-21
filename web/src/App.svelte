<script lang="ts">
  import { t } from './lib/i18n.svelte'
  import { router } from './lib/router.svelte'
  import { toggle } from './lib/player.svelte'
  import Sidebar from './components/Sidebar.svelte'
  import About from './components/About.svelte'
  import PlayerBar from './components/PlayerBar.svelte'
  import MiniPlayer from './components/MiniPlayer.svelte'
  import FullPlayer from './components/FullPlayer.svelte'
  import MobileNav from './components/MobileNav.svelte'
  import Icon from './components/Icon.svelte'
  import Home from './views/Home.svelte'
  import Search from './views/Search.svelte'
  import List from './views/List.svelte'
  import Library from './views/Library.svelte'
  import Android from './views/Android.svelte'
  import Top from './views/Top.svelte'
  import Auth from './views/Auth.svelte'
  import DeleteAccount from './views/DeleteAccount.svelte'
  import AccountButton from './components/AccountButton.svelte'
  import ThemeSwitch from './components/ThemeSwitch.svelte'
  import StationView from './views/Station.svelte'
  import Playlists from './views/Playlists.svelte'
  import { toast } from './lib/share.svelte'
  import Dialog from './components/Dialog.svelte'
  import Geek from './components/Geek.svelte'
  import UpdatePill from './components/UpdatePill.svelte'
  import { geek, toggleGeek } from './lib/geek.svelte'

  let full = $state(false)
  let scrolled = $state(false)
  const r = $derived(router.route)

  // Uždaryti pilną grotuvą „atgal“ mygtuku telefone.
  function openFull() {
    full = true
    history.pushState({ full: true }, '')
  }
  function closeFull() {
    if (history.state?.full) history.back()
    else full = false
  }
  addEventListener('popstate', () => { if (full) full = false })

  function key(e: KeyboardEvent) {
    const t = e.target as HTMLElement
    const typing = /INPUT|TEXTAREA|SELECT/.test(t.tagName) || t.isContentEditable
    if (e.code === 'Space' && !typing && t.tagName !== 'BUTTON') {
      e.preventDefault()
      toggle()
    }
    if (e.code === 'KeyG' && !typing && !e.metaKey && !e.ctrlKey && !e.altKey) toggleGeek()
  }
</script>

<svelte:window onkeydown={key} />

<UpdatePill />
<div class="app">
  <aside class="d"><Sidebar /></aside>
  <main onscroll={(e) => (scrolled = (e.currentTarget as HTMLElement).scrollTop > 40)}>
    <div class="topbar d" class:scrolled>
      <button onclick={() => history.back()} aria-label={t('Atgal', 'Back')}><Icon name="back" size={22} /></button>
      <button onclick={() => history.forward()} aria-label={t('Pirmyn', 'Forward')} style="transform:scaleX(-1)"><Icon name="back" size={22} /></button>
      <span class="grow"></span>
      <ThemeSwitch />
      <AccountButton />
    </div>
    <div class="view">
      {#if r.name === 'home'}<Home />
      {:else if r.name === 'search'}<Search q={r.q} />
      {:else if r.name === 'country'}{#key r.code}<List src={{ kind: 'country', code: r.code }} />{/key}
      {:else if r.name === 'tag'}{#key r.tag}<List src={{ kind: 'tag', tag: r.tag }} />{/key}
      {:else if r.name === 'favorites'}<List src={{ kind: 'favorites' }} />
      {:else if r.name === 'recent'}<List src={{ kind: 'recent' }} />
      {:else if r.name === 'library'}<Library />
      {:else if r.name === 'top'}<Top period={r.period} />
      {:else if r.name === 'login' || r.name === 'register' || r.name === 'forgot'}{#key r.name}<Auth mode={r.name} />{/key}
      {:else if r.name === 'delete'}<DeleteAccount />
      {:else if r.name === 'reset'}{#key r.token}<Auth mode="reset" token={r.token} />{/key}
      {:else if r.name === 'station'}{#key r.id}<StationView id={r.id} />{/key}
      {:else if r.name === 'playlist'}{#key r.id}<List src={{ kind: 'playlist', id: r.id }} />{/key}
      {:else if r.name === 'pub'}{#key r.id}<List src={{ kind: 'pub', id: r.id }} />{/key}
      {:else if r.name === 'playlists'}<Playlists />
      {:else if r.name === 'android'}<Android />{/if}
      <About />
    </div>
  </main>
  <div class="d bar">{#if geek.on}<Geek />{/if}<PlayerBar /></div>
  <div class="m dock">
    <MiniPlayer open={openFull} />
    <MobileNav />
  </div>
</div>
{#if full}<div class="m"><FullPlayer close={closeFull} /></div>{/if}
{#if toast.text}<div class="toast" role="status">{toast.text}{#if toast.action}{@const a = toast.action}<button class="tact" onclick={() => { a.run(); toast.text = '' }}>{a.label}</button>{/if}</div>{/if}
<Dialog />

<style>
  .app { height: 100dvh; display: grid; grid-template-columns: minmax(240px, 320px) 1fr; grid-template-rows: minmax(0, 1fr) auto; gap: 8px; padding: 8px 8px 0; }
  aside { min-height: 0; display: flex; flex-direction: column; }
  aside > :global(nav) { flex: 1; }
  main { background: var(--panel); border-radius: 8px; overflow-y: auto; overflow-x: hidden; position: relative; scrollbar-color: var(--scroll) transparent; }
  .topbar { position: sticky; top: 0; z-index: 5; height: 64px; display: flex; align-items: center; gap: 8px; padding: 0 24px; transition: background .25s; }
  .topbar.scrolled { background: color-mix(in srgb, var(--panel) 85%, transparent); backdrop-filter: blur(12px); }
  .grow { flex: 1; }
  .topbar > button { width: 32px; height: 32px; border-radius: 50%; background: var(--round); display: grid; place-items: center; }
  .view { padding: 0 12px; }
  .bar { grid-column: 1 / -1; }
  .m { display: none; }
  .toast { max-width: calc(100vw - 32px); overflow-wrap: anywhere; position: fixed; left: 50%; bottom: 104px; transform: translateX(-50%); z-index: 60; background: var(--btn); color: var(--on-btn); font-weight: 600; font-size: 14px;
           padding: 10px 18px; border-radius: 8px; box-shadow: 0 8px 24px var(--shadow); animation: tin .2s ease-out; }
  @keyframes tin { from { opacity: 0; transform: translate(-50%, 8px); } }
  .tact { margin-left: 14px; font-weight: 800; color: var(--btn-accent); text-decoration: underline; }
  @media (max-width: 760px) { .toast { bottom: 150px; } }
  @media (max-width: 760px) {
    .app { display: block; padding: 0; }
    .d { display: none !important; }
    .m { display: block; }
    main { height: 100dvh; border-radius: 0; background: var(--bg); padding: max(8px, env(safe-area-inset-top)) 16px 150px; }
    .view { padding: 0; }
    .dock { position: fixed; left: 0; right: 0; bottom: 0; z-index: 20; background: linear-gradient(180deg, transparent 0, color-mix(in srgb, var(--bg) 85%, transparent) 34%, var(--bg) 60%); padding-top: 16px; }
  }
</style>
