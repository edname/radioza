<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { notHere, playable, type Station } from '../lib/api'
  import { countryName, flag } from '../lib/countries'
  import { insertIntoPlaylist, isFav, lib, removeFromPlaylist, toggleFav } from '../lib/library.svelte'
  import { play, player, toggle } from '../lib/player.svelte'
  import { revealOnce } from '../lib/reveal'
  import { say } from '../lib/share.svelte'
  import Cover from './Cover.svelte'
  import Icon from './Icon.svelte'
  import Eq from './Eq.svelte'
  import StationMenu from './StationMenu.svelte'

  let { station, n, list, note = '', playlist = '' }: { station: Station; n: number; list: Station[]; note?: string; playlist?: string } = $props()
  const active = $derived(player.station?.uuid === station.uuid)
  const on = $derived(active && (player.state === 'playing' || player.state === 'loading'))
  const kbps = $derived(Math.max(...(station.variants.length ? station.variants : [station]).map((v) => v.bitrate)))

  // Naršyklė negroja (HLS) – bibliotekoje lieka, bet pažymėta (Android programa groja).
  const off = $derived(!playable(station))

  let row: HTMLElement | undefined = $state()
  $effect(() => { if (active && row) revealOnce(row) })

  // Grojaraštyje – „prisegta“ žymė (kaip širdelė): vienas paspaudimas pašalina, pranešime – „Atšaukti“.
  function unpin() {
    const p = lib.playlists.find((x) => x.id === playlist)
    if (!p) return
    const at = p.stations.findIndex((x) => x.uuid === station.uuid)
    removeFromPlaylist(playlist, station.uuid)
    say(t(`Pašalinta iš „${p.name}“`, `Removed from “${p.name}”`), 5000, { label: t('Atšaukti', 'Undo'), run: () => insertIntoPlaylist(playlist, station, Math.max(0, at)) })
  }

  function click() {
    if (off) say(notHere(), 4000)
    else if (active) toggle()
    else play(station, list)
  }
</script>

<div bind:this={row} class="row" class:active class:off class:inpl={!!playlist} title={off ? notHere() : undefined} role="button" tabindex="0" ondblclick={click} onkeydown={(e) => e.key === 'Enter' && click()}>
  <button class="num" onclick={click} aria-label={on ? t('Pauzė', 'Pause') : t('Groti', 'Play')}>
    {#if on}<span class="eqw"><Eq /></span>{:else}<span class="n">{n}</span>{/if}
    <span class="pi"><Icon name={on ? 'pause' : 'play'} size={16} /></span>
  </button>
  <button class="main" onclick={click}>
    <Cover {station} size={40} />
    <span class="txt">
      <span class="name">{station.name}</span>
      <span class="sub">{off ? t('Naršyklėje negroja', 'Doesn’t play in browser') : (active && player.song) || station.tags.slice(0, 3).join(', ') || countryName(station.country)}</span>
      {#if note}<span class="mnote">{note}</span>{/if}
    </span>
  </button>
  <span class="country">{flag(station.country)} {countryName(station.country)}</span>
  <span class="acts">
    <button class="fav" class:on={isFav(station.uuid)} onclick={() => toggleFav(station)}
      aria-label={isFav(station.uuid) ? t('Pašalinti iš mėgstamų', 'Remove from Liked') : t('Į mėgstamas', 'Add to Liked')}>
      <Icon name="heart" size={18} filled={isFav(station.uuid)} />
    </button>
    {#if playlist}
      <button class="pin" onclick={unpin} aria-label={t('Pašalinti iš grojaraščio', 'Remove from playlist')} title={t('Pašalinti iš grojaraščio', 'Remove from playlist')}>
        <span class="ok"><Icon name="check" size={14} stroke={3} /></span><span class="rm"><Icon name="x" size={14} stroke={3} /></span>
      </button>
    {/if}
    <span class="more"><StationMenu {station} {playlist} /></span>
  </span>
  <span class="kbps" class:note={!!note}>{note || (kbps > 0 ? kbps + ' kbps' : '')}</span>
</div>

<style>
  .off .main, .off .num { opacity: .45; }
  .row { display: grid; grid-template-columns: 32px minmax(0, 1fr) minmax(0, .6fr) 68px var(--last, 72px); align-items: center; gap: 12px;
         padding: 6px 12px; border-radius: 6px; color: var(--dim); }
  .row:hover, .row:focus-within { background: var(--hover); }
  .num { width: 32px; text-align: center; color: var(--dim); font-variant-numeric: tabular-nums; display: grid; place-items: center; }
  .pi { display: none; color: var(--text); }
  .row:hover .n, .row:hover .eqw { display: none; }
  .row:hover .pi { display: block; }
  .main { display: flex; align-items: center; gap: 12px; min-width: 0; text-align: left; }
  .txt { display: flex; flex-direction: column; min-width: 0; }
  .name { color: var(--text); font-size: 16px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .active .name, .active .n { color: var(--accent-text); }
  .sub { font-size: 14px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .country { font-size: 14px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .kbps { font-size: 13px; text-align: right; font-variant-numeric: tabular-nums; }
  .kbps.note { color: var(--text); white-space: nowrap; }
  .mnote { display: none; font-size: 13px; color: var(--accent-text); }
  .acts { display: flex; align-items: center; gap: 4px; }
  .more { visibility: hidden; }
  .row:hover .more, .row:focus-within .more { visibility: visible; }
  .fav { visibility: hidden; color: var(--dim); display: grid; place-items: center; }
  .fav:hover { color: var(--text); }
  .fav.on { visibility: visible; color: var(--accent-text); }
  .row:hover .fav { visibility: visible; }
  .row.inpl { grid-template-columns: 32px minmax(0, 1fr) minmax(0, .6fr) 96px var(--last, 72px); }
  .pin { width: 22px; height: 22px; border-radius: 50%; display: grid; place-items: center; background: var(--accent); color: #000; flex: none; }
  .pin .rm { display: none; }
  .pin:hover { background: var(--btn); color: var(--on-btn); }
  .pin:hover .ok { display: none; }
  .pin:hover .rm { display: block; }
  @media (max-width: 760px) {
    .row { grid-template-columns: minmax(0, 1fr) 68px; padding: 6px 4px; }
    .row.inpl { grid-template-columns: minmax(0, 1fr) 96px; }
    .more { visibility: visible; }
    .num, .country, .kbps { display: none; }
    .mnote { display: block; }
    .fav { visibility: visible; }
    .main :global(.cover) { width: 48px !important; height: 48px !important; }
  }
</style>
