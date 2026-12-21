<script lang="ts">
  import type { Station } from '../lib/api'
  import { tint } from '../lib/art'
  import Cover from './Cover.svelte'
  import Icon from './Icon.svelte'

  // Grojaraščio viršelis: 4 pirmų stočių logotipai (2×2), mažiau – pirmos stoties, nėra – spalvotas kvadratas.
  let { stations, seed, radius = 6 }: { stations: Station[]; seed: string; radius?: number } = $props()
</script>

<div class="mo" style="border-radius:{radius}px; --c:{tint(seed, 30)}">
  {#if stations.length >= 4}
    {#each stations.slice(0, 4) as s (s.uuid)}<Cover station={s} size="100%" radius={0} />{/each}
  {:else if stations.length}
    <div class="one"><Cover station={stations[0]} size="100%" radius={0} /></div>
  {:else}
    <div class="one empty"><Icon name="list" size={40} /></div>
  {/if}
</div>

<style>
  .mo { display: grid; grid-template-columns: 1fr 1fr; aspect-ratio: 1; overflow: hidden; background: var(--c); }
  .mo :global(.cover) { aspect-ratio: 1; }
  .one { grid-column: 1 / -1; grid-row: 1 / span 2; }
  .empty { display: grid; place-items: center; color: rgba(255, 255, 255, .8); background: linear-gradient(135deg, color-mix(in srgb, var(--c) 70%, #fff), var(--c)); }
</style>
