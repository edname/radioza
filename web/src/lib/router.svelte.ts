import { pathStation } from './link'

// Paprastas maršrutizatorius per # (statiniai failai, jokio serverio pusės maršrutizavimo).
// Adreso kelias rodo grojančią stotį (/s/<pavadinimas>/<uuid>, žr. player.svelte.ts syncUrl), # – rodinį.
// „#/s“ be uuid – kelyje esančios stoties puslapis.
export type Route =
  | { name: 'home' }
  | { name: 'search'; q: string }
  | { name: 'country'; code: string }
  | { name: 'tag'; tag: string }
  | { name: 'favorites' }
  | { name: 'recent' }
  | { name: 'library' }
  | { name: 'android' }
  | { name: 'top'; period: 'day' | 'week' | 'month' }
  | { name: 'login' }
  | { name: 'register' }
  | { name: 'forgot' }
  | { name: 'reset'; token: string }
  | { name: 'delete' }
  | { name: 'playlist'; id: string }
  | { name: 'pub'; id: string }
  | { name: 'playlists' }
  | { name: 'station'; id: string }

function parse(h: string): Route {
  const [path, qs] = h.replace(/^#/, '').split('?')
  const p = path.split('/').filter(Boolean).map(decodeURIComponent)
  switch (p[0]) {
    case 'search': return { name: 'search', q: new URLSearchParams(qs).get('q') || '' }
    case 'country': return p[1] ? { name: 'country', code: p[1].toUpperCase() } : { name: 'search', q: '' }
    case 'tag': return p[1] ? { name: 'tag', tag: p[1] } : { name: 'search', q: '' }
    case 'favorites': return { name: 'favorites' }
    case 'recent': return { name: 'recent' }
    case 'library': return { name: 'library' }
    case 'android': return { name: 'android' }
    case 'login': return { name: 'login' }
    case 'register': return { name: 'register' }
    case 'forgot': return { name: 'forgot' }
    case 'reset': return { name: 'reset', token: p[1] || '' }
    case 'istrinti-paskyra': return { name: 'delete' }
    case 's': {
      const id = p[1]?.toLowerCase() || pathStation()
      return id ? { name: 'station', id } : { name: 'home' }
    }
    case 'playlist': return p[1] ? { name: 'playlist', id: p[1] } : { name: 'library' }
    case 'p': return p[1] ? { name: 'pub', id: p[1] } : { name: 'playlists' }
    case 'playlists': return { name: 'playlists' }
    case 'top': return { name: 'top', period: p[1] === 'day' || p[1] === 'month' ? p[1] : 'week' }
    default: return { name: 'home' }
  }
}

// Atidaryta svetima stoties nuoroda (ne ta stotis, kuri groja šiame įrenginyje) be rodinio → stoties puslapis.
// Savo puslapio atnaujinimas (F5) – lieka tas pats rodinys.
export const linked = (() => {
  const id = pathStation()
  if (!id) return ''
  let mine = ''
  try { mine = JSON.parse(localStorage.getItem('rz.now') || 'null')?.station?.uuid || '' } catch { /* nėra */ }
  if (id === mine) return ''
  if (!location.hash || location.hash === '#' || location.hash === '#/') history.replaceState(null, '', location.pathname + '#/s')
  return id
})()

export const router = $state({ route: parse(location.hash) as Route })

addEventListener('hashchange', () => {
  router.route = parse(location.hash)
  document.querySelector('main')?.scrollTo(0, 0)
})

export const go = (h: string) => { location.hash = h }
