<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import type { Station } from '../lib/api'
  import { addToPlaylist, createPlaylist, isFav, lib, removeFromPlaylist, toggleFav } from '../lib/library.svelte'
  import { go } from '../lib/router.svelte'
  import { share } from '../lib/share.svelte'
  import Icon from './Icon.svelte'

  // Stoties veiksmai (⋯): mėgstama, į grojaraštį, pašalinti iš šio grojaraščio.
  let { station, playlist = '' }: { station: Station; playlist?: string } = $props()
  let open = $state(false)
  let lists = $state(false)
  let up = $state(false)
  let btn: HTMLButtonElement

  function toggle() {
    open = !open
    lists = false
    if (open) up = btn.getBoundingClientRect().bottom > innerHeight - 320
  }
  function close() { open = false; lists = false }
</script>

<span class="sm">
  <button bind:this={btn} class="dots" onclick={toggle} aria-label={t('Daugiau veiksmų', 'More options')} aria-expanded={open}><Icon name="more" size={20} /></button>
  {#if open}
    <button class="backdrop" onclick={close} aria-label={t('Uždaryti', 'Close')}></button>
    <div class="menu" class:up role="menu">
      {#if !lists}
        <button role="menuitem" onclick={() => { toggleFav(station); close() }}>
          <Icon name="heart" size={18} filled={isFav(station.uuid)} />{isFav(station.uuid) ? t('Pašalinti iš mėgstamų', 'Remove from Liked') : t('Į mėgstamas', 'Add to Liked')}</button>
        <button role="menuitem" onclick={() => (lists = true)}><Icon name="plus" size={18} />{t('Pridėti į grojaraštį', 'Add to playlist')}</button>
        <button role="menuitem" onclick={() => { close(); share(station) }}><Icon name="share" size={18} />{t('Dalintis', 'Share')}</button>
        <button role="menuitem" onclick={() => { close(); go(`#/s/${station.uuid}`) }}><Icon name="radio" size={18} />{t('Stoties puslapis', 'Go to station')}</button>
        {#if playlist}
          <button role="menuitem" onclick={() => { removeFromPlaylist(playlist, station.uuid); close() }}><Icon name="trash" size={18} />{t('Pašalinti iš šio grojaraščio', 'Remove from this playlist')}</button>
        {/if}
      {:else}
        <button role="menuitem" onclick={() => { const id = createPlaylist(); addToPlaylist(id, station); close(); go(`#/playlist/${id}`) }}>
          <Icon name="plus" size={18} />{t('Naujas grojaraštis', 'New playlist')}</button>
        {#each lib.playlists as p (p.id)}
          {@const has = p.stations.some((s) => s.uuid === station.uuid)}
          <button role="menuitem" disabled={has} onclick={() => { addToPlaylist(p.id, station); close() }}>
            <Icon name={has ? 'check' : 'list'} size={18} />{p.name}</button>
        {/each}
      {/if}
    </div>
  {/if}
</span>

<style>
  .sm { position: relative; display: inline-flex; }
  .dots { color: var(--dim); padding: 4px; display: grid; place-items: center; }
  .dots:hover { color: var(--text); }
  .backdrop { position: fixed; inset: 0; z-index: 30; cursor: default; }
  .menu { position: absolute; right: 0; top: 30px; z-index: 31; min-width: 230px; max-height: 300px; overflow-y: auto; background: var(--menu); border-radius: 6px; padding: 4px;
          box-shadow: 0 16px 24px var(--shadow), 0 0 0 1px var(--menu-ring); }
  .menu.up { top: auto; bottom: 30px; }
  .menu button { display: flex; align-items: center; gap: 10px; width: 100%; padding: 11px 12px; border-radius: 4px; font-size: 14px; text-align: left; color: var(--text); white-space: nowrap; }
  .menu button:hover:not(:disabled) { background: var(--menu-hover); }
  .menu button:disabled { color: var(--dim); }
</style>
