import { rzFetch, session } from './session'

// Trumpa stoties nuoroda radioza.lt/<šalis>/<pavadinimas> (pvz. /lt/relax-fm-lietuva) – ją priskiria serveris
// (GET /v1/link/<uuid>, docs/api.md) ir ji nebesikeičia, todėl laikoma ir naršyklėje (rz.links). Atidarius tokią
// nuorodą, serveris į puslapį įrašo <meta name="rz-station" content="<uuid>">.

const UUID = /^\/s\/(?:[^/]+\/)?([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\/?$/
const KEY = 'rz.links'

let current = (
  document.querySelector<HTMLMetaElement>('meta[name="rz-station"]')?.content ||
  location.pathname.match(UUID)?.[1] || ''
).toLowerCase()

// Šalies puslapis radioza.lt/lt (serveris įrašo <meta name="rz-country">) → tos šalies sąrašas.
const country = document.querySelector<HTMLMetaElement>('meta[name="rz-country"]')?.content || ''
if (country && !location.hash) history.replaceState(null, '', `${location.pathname}#/country/${country}`)

// Nežinoma trumpa nuoroda (serveris atsakė 404) – adresas grąžinamas į pradžią.
if (!current && !country && /^\/([a-z]{2}|s)(\/|$)/.test(location.pathname)) history.replaceState(null, '', '/' + location.hash)

/** Stotis, kurią rodo adreso kelias, arba ''. */
export const pathStation = () => current

/** Adreso kelias – stoties nuoroda (+ # rodinys), be naujo įrašo naršyklės istorijoje. */
export function setPath(path: string, uuid: string, hash: string) {
  current = uuid
  if (path + hash !== location.pathname + location.hash) history.replaceState(history.state, '', path + hash)
}

let cache: Record<string, string> = {}
try { cache = JSON.parse(localStorage.getItem(KEY) || '{}') } catch { /* nėra */ }
const pending = new Map<string, Promise<string>>()

/** Stoties kelias („/lt/relax-fm-lietuva“); nepavykus – senas „/s/<uuid>“ (serveris jį nukreipia į trumpą). */
export function stationLink(s: { uuid: string }): Promise<string> {
  const id = s.uuid
  if (cache[id]) return Promise.resolve(cache[id])
  let p = pending.get(id)
  if (!p) {
    p = (async () => {
      try {
        if (!(await session)) throw new Error('be sesijos')
        const r = await rzFetch(`/v1/link/${encodeURIComponent(id)}`, { credentials: 'same-origin' })
        if (!r.ok) throw new Error('HTTP ' + r.status)
        const { path } = (await r.json()) as { path: string }
        if (!/^\/[a-z0-9/-]+$/.test(path)) throw new Error('blogas kelias')
        cache[id] = path
        try { localStorage.setItem(KEY, JSON.stringify(cache)) } catch { /* pilna */ }
        return path
      } catch {
        return `/s/${id}`
      } finally {
        pending.delete(id)
      }
    })()
    pending.set(id, p)
  }
  return p
}
