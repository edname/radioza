import { i18n, t, type Lang } from './i18n.svelte'
import { router } from './router.svelte'

// Serverio į puslapį įrašytas aprašas (server/cmd/radioza/seo.go, pradžiai – index.html): jį skaito paieškos sistemos,
// o lankytojui jis perkeliamas į to paties rodinio apačią (components/About.svelte). Kitiems rodiniams nerodomas.
// Serveris kalbą spėja iš naršyklės antraštės; jei sąsajos kalba kita, tas pats puslapis paimamas su ?lang=.
type Page = { key: string; title: string; about: Partial<Record<Lang, HTMLElement>> }

const path = location.pathname
let page = $state.raw<Page | null>(read(document))
document.getElementById('ssr')?.remove()

function read(d: Document): Page | null {
  const box = d.getElementById('ssr')
  if (!box) return null
  const p: Page = { key: box.dataset.for || '', title: d.title, about: {} }
  for (const el of box.querySelectorAll<HTMLElement>('.about')) p.about[el.lang === 'en' ? 'en' : 'lt'] = document.importNode(el, true)
  return p
}

$effect.root(() => {
  $effect(() => {
    const lang = i18n.lang
    if (!page || page.about[lang]) return
    const key = page.key
    fetch(`${path}?lang=${lang}`).then((r) => (r.ok ? r.text() : '')).then((h) => {
      const p = h ? read(new DOMParser().parseFromString(h, 'text/html')) : null
      if (p?.key === key && p.about[lang] && i18n.lang === lang) page = p
    }).catch(() => { /* lieka ankstesnis */ })
  })
})

const key = $derived.by(() => {
  const r = router.route
  return r.name === 'home' ? 'home' : r.name === 'station' ? `station:${r.id}` : r.name === 'country' ? `country:${r.code}` : ''
})

/** Aprašas dabartiniam rodiniui arba null. */
export const about = () => (page && page.key === key ? page.about[i18n.lang] || Object.values(page.about)[0] || null : null)

/** Skirtuko pavadinimas, kai negroja: serverio parinktas šiam rodiniui („ZipFM – klausyk gyvai internetu | RadioZA“) arba bendras. */
export const viewTitle = () =>
  page && key !== 'home' && page.key === key ? page.title : t('RadioZA – pasaulio radijas', 'RadioZA – world radio')
/** Ar serveris turi pavadinimą šiam rodiniui. */
export const hasTitle = () => !!page && key !== 'home' && page.key === key
