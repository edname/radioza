<script lang="ts">
  import { listPublic, type PubList } from '../lib/public.svelte'
  import PubCard from '../components/PubCard.svelte'
  import Icon from '../components/Icon.svelte'
  import { t } from '../lib/i18n.svelte'

  // Visi vieši klausytojų grojaraščiai (#/playlists): daugiausia sekėjų viršuje, paieška pavadinime, autoriuje, stotyse.
  let q = $state('')
  let lists = $state<PubList[] | null>(null)
  let err = $state(false)
  let timer = 0
  let seq = 0
  function load(text: string) {
    const my = ++seq
    listPublic(text.trim(), 100).then((l) => { if (my === seq) { lists = l; err = false } }).catch(() => { if (my === seq) err = true })
  }
  load('')
  const input = () => { clearTimeout(timer); timer = window.setTimeout(() => load(q), 250) }
</script>

<div class="pv">
  <h1>{t('Klausytojų grojaraščiai', 'Listener playlists')}</h1>
  <p class="lead">{t('Grojaraščiai, kuriuos RadioZA klausytojai padarė viešus. Savo grojaraštį gali paskelbti jo puslapyje –', 'Playlists that RadioZA listeners have made public. You can publish your own from its page –')} <b>{t('Padaryti viešą', 'Make public')}</b>.</p>
  <label class="box"><Icon name="search" size={18} /><input bind:value={q} oninput={input} placeholder={t('Ieškoti: pavadinimas, autorius, stotis', 'Search: name, author, station')} /></label>
  {#if err}<p class="dim">{t('Nepavyko įkelti – bandyk vėliau.', 'Couldn’t load – try again later.')}</p>
  {:else if lists === null}<p class="dim">{t('Įkeliama…', 'Loading…')}</p>
  {:else if !lists.length}<p class="dim">{q.trim() ? t(`Nieko nerasta pagal „${q.trim()}“.`, `Nothing found for “${q.trim()}”.`) : t('Viešų grojaraščių dar nėra – būk pirmas!', 'No public playlists yet – be the first!')}</p>
  {:else}<div class="grid">{#each lists as p (p.id)}<PubCard {p} />{/each}</div>{/if}
</div>

<style>
  .pv { padding: 8px 12px 24px; }
  h1 { font-size: 28px; margin: 8px 0 6px; letter-spacing: -.02em; }
  .lead { color: var(--dim); margin: 0 0 16px; font-size: 14px; }
  .box { display: flex; align-items: center; gap: 10px; max-width: 420px; background: var(--field); border-radius: 500px; padding: 0 16px; height: 44px;
         color: var(--dim); border: 1px solid transparent; margin-bottom: 16px; }
  .box:focus-within { border-color: var(--text); color: var(--text); }
  input { flex: 1; min-width: 0; background: none; border: 0; outline: 0; color: var(--text); font: inherit; font-size: 15px; }
  .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(168px, 1fr)); margin: 0 -12px; }
  .dim { color: var(--dim); }
  @media (max-width: 760px) { .pv { padding: 8px 0 24px; } .grid { grid-template-columns: 1fr 1fr; gap: 16px; margin: 0; } }
</style>
