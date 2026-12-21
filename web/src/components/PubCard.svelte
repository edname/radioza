<script lang="ts">
  import type { PubList } from '../lib/public.svelte'
  import Mosaic from './Mosaic.svelte'

  let { p }: { p: PubList } = $props()
</script>

<a class="card" href="#/p/{p.id}">
  <div class="art"><Mosaic stations={p.stations} seed={p.id} /></div>
  <div class="name">{p.name}</div>
  <div class="sub">{p.author}</div>
</a>

<style>
  .card { display: block; padding: 12px; border-radius: 8px; min-width: 0; transition: background .2s; }
  .card:hover { background: var(--hover); }
  .art { margin-bottom: 10px; box-shadow: 0 8px 24px var(--shadow); border-radius: 6px; }
  .name { font-weight: 700; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .sub { color: var(--dim); font-size: 14px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; margin-top: 2px; }
  @media (max-width: 760px) { .card { padding: 0; } .card:hover { background: none; } }
</style>
