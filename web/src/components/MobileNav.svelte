<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { router } from '../lib/router.svelte'
  import Icon from './Icon.svelte'

  const r = $derived(router.route.name)
</script>

<nav class="tabs">
  <a href="#/" class:on={r === 'home'}><Icon name="home" size={24} stroke={r === 'home' ? 2.6 : 2} /><span>{t('Pradžia', 'Home')}</span></a>
  <a href="#/search" class:on={['search', 'country', 'tag'].includes(r)}><Icon name="search" size={24} /><span>{t('Paieška', 'Search')}</span></a>
  <a href="#/library" class:on={['library', 'favorites', 'recent'].includes(r)}><Icon name="library" size={24} /><span>{t('Biblioteka', 'Library')}</span></a>
  <a href="#/android" class:on={r === 'android'}><Icon name="phone" size={24} /><span>{t('Programa', 'App')}</span></a>
</nav>

<style>
  .tabs { display: grid; grid-template-columns: repeat(4, 1fr); padding: 8px 0 max(8px, env(safe-area-inset-bottom)); }
  a { display: flex; flex-direction: column; align-items: center; gap: 4px; font-size: 11px; color: var(--dim); }
  a.on { color: var(--text); }
</style>
