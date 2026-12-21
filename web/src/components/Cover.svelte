<script lang="ts">
  import type { Station } from '../lib/api'
  import { initials, logo, tint } from '../lib/art'

  // Inicialai matomi visada, logotipas uždengia juos tik įsikrovęs: kraunantis ar nepavykus nėra balto
  // „mirgėjimo“. Būsena siejama su adresu, ne su stoties objektu – tas pats logotipas
  // naujame objekte (sąrašas atnaujintas) iš naujo nekraunamas.
  let { station, size = 48, radius = 4 }: { station: Station; size?: number | string; radius?: number } = $props()
  const src = $derived(logo(station.favicon))
  let loaded = $state('')
  let failed = $state('')
  const px = $derived(typeof size === 'number' ? size + 'px' : size)
</script>

<div class="cover" style="width:{px};height:{px};border-radius:{radius}px;background:{tint(station.name, 30)}">
  {#if !src || loaded !== src}<span>{initials(station.name)}</span>{/if}
  {#if src && failed !== src}
    <img {src} alt="" loading="lazy" referrerpolicy="no-referrer" class:on={loaded === src}
      onload={(e) => { const i = e.currentTarget as HTMLImageElement; if (i.naturalWidth > 1) loaded = src; else failed = src }}
      onerror={() => (failed = src)} />
  {/if}
</div>

<style>
  .cover { flex: none; container-type: inline-size; display: grid; place-items: center; overflow: hidden; position: relative; }
  img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: contain; background: #fff; opacity: 0; transition: opacity .15s; }
  img.on { opacity: 1; }
  span { font-size: 36cqi; font-weight: 800; color: rgba(255, 255, 255, .92); letter-spacing: -.02em; }
</style>
