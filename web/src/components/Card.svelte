<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { notHere, playable, type Station } from '../lib/api'
  import { countryName, flag } from '../lib/countries'
  import { play, player, toggle } from '../lib/player.svelte'
  import { say } from '../lib/share.svelte'
  import Cover from './Cover.svelte'
  import Icon from './Icon.svelte'

  let { station, list }: { station: Station; list: Station[] } = $props()
  const active = $derived(player.station?.uuid === station.uuid)
  const on = $derived(active && (player.state === 'playing' || player.state === 'loading'))
  const off = $derived(!playable(station)) // bibliotekoje lieka, bet pažymėta
  const click = () => (off ? say(notHere(), 4000) : active ? toggle() : play(station, list))
</script>

<div class="card" class:active class:off title={off ? notHere() : undefined}>
  <button class="hit" onclick={click} aria-label={`${on ? t('Pauzė', 'Pause') : t('Groti', 'Play')}: ${station.name}`}></button>
  <div class="art">
    <Cover {station} size="100%" radius={6} />
    <span class="play" class:show={on}><Icon name={on ? 'pause' : 'play'} size={22} /></span>
  </div>
  <div class="name">{station.name}</div>
  <div class="sub">{off ? t('Naršyklėje negroja', 'Doesn’t play in browser') : (active && player.song) || `${flag(station.country)} ${countryName(station.country)}`}</div>
</div>

<style>
  .off .art, .off .name { opacity: .45; }
  .card { position: relative; padding: 12px; border-radius: 8px; min-width: 0; transition: background .2s; }
  .card:hover { background: var(--hover); }
  .hit { position: absolute; inset: 0; z-index: 1; border-radius: 8px; }
  .art { position: relative; aspect-ratio: 1; margin-bottom: 10px; box-shadow: 0 8px 24px var(--shadow); border-radius: 6px; }
  .art :global(.cover) { aspect-ratio: 1; }
  .play { position: absolute; right: 8px; bottom: 8px; width: 48px; height: 48px; border-radius: 50%; background: var(--accent);
          color: #000; display: grid; place-items: center; box-shadow: 0 8px 16px rgba(0, 0, 0, .35);
          opacity: 0; transform: translateY(8px); transition: all .25s; pointer-events: none; z-index: 2; }
  .card:hover .play, .play.show { opacity: 1; transform: none; }
  .name { font-weight: 700; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .active .name { color: var(--accent-text); }
  .sub { color: var(--dim); font-size: 14px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; margin-top: 2px; }
  @media (max-width: 760px) { .card { padding: 0; } .card:hover { background: none; } .play { display: none; } }
</style>
