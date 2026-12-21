// Vieši grojaraščiai:
// serverio GET /v1/playlists (?q=) ir /v1/playlists/<id> (docs/api.md). Sekamų grojaraščių
// pavadinimai ir autoriai kešuojami (rz.pub), kad biblioteka juos rodytų iš karto.
import type { Station } from './api'
import { fromSJ } from './library.svelte'
import { rzFetch, session } from './session'

export interface PubList {
  id: string; name: string; author: string; created: number; t: number; count: number; followers: number
  stations: Station[]; mine?: boolean
}

type Raw = Omit<PubList, 'stations'> & { stations?: Parameters<typeof fromSJ>[0][] }
const conv = (r: Raw): PubList => ({ ...r, stations: (r.stations || []).map(fromSJ) })

const KEY = 'rz.pub'
type Brief = { name: string; author: string; count: number; gone?: boolean }
const read = (): Record<string, Brief> => { try { return JSON.parse(localStorage.getItem(KEY) || '{}') } catch { return {} } }
/** Sekamų (ir matytų) grojaraščių trumpa informacija bibliotekai ir šoninei juostai. */
export const briefs = $state<Record<string, Brief>>(read())
function remember(id: string, b: Brief) {
  briefs[id] = b
  try { localStorage.setItem(KEY, JSON.stringify(briefs)) } catch { /* pilna */ }
}

export async function listPublic(q = '', limit = 30): Promise<PubList[]> {
  await session
  const r = await rzFetch(`/v1/playlists?limit=${limit}${q ? `&q=${encodeURIComponent(q)}` : ''}`, { credentials: 'same-origin' })
  if (!r.ok) throw new Error(`HTTP ${r.status}`)
  return ((await r.json()).playlists as Raw[]).map(conv)
}

/** Vienas viešas grojaraštis; null – nebėra (ištrintas ar padarytas privačiu). */
export async function getPublic(id: string): Promise<PubList | null> {
  await session
  const r = await rzFetch(`/v1/playlists/${encodeURIComponent(id)}`, { credentials: 'same-origin', cache: 'no-store' })
  if (r.status === 404) {
    if (briefs[id]) remember(id, { ...briefs[id], gone: true })
    return null
  }
  if (!r.ok) throw new Error(`HTTP ${r.status}`)
  const p = conv(await r.json())
  remember(id, { name: p.name, author: p.author, count: p.count })
  return p
}

/** Nuoroda dalintis: https://radioza.lt/#/p/<id>. */
export const publicUrl = (id: string) => `${location.origin}/#/p/${id}`

const asked = new Set<string>()
/** Sekamiems grojaraščiams, kurių dar nematėme, – pavadinimas ir autorius (vieną kartą per apsilankymą). */
export function ensureBriefs(ids: string[]) {
  for (const id of ids) if (!briefs[id] && !asked.has(id)) { asked.add(id); getPublic(id).catch(() => asked.delete(id)) }
}
