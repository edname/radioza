// Radio Browser katalogas tiesiai iš naršyklės (CORS leidžiamas). Ta pati logika kaip Android RadioBrowser.kt:
// populiarumo tvarka, dublikatai išmetami, tos pačios stoties kiti srautai tampa variantais (kokybei).

export interface Stream { url: string; codec: string; bitrate: number }
export interface Station {
  uuid: string
  name: string
  url: string
  country: string
  codec: string
  bitrate: number
  tags: string[]
  clicks: number
  favicon: string
  homepage: string
  variants: Stream[]
}
export interface Country { code: string; count: number }

import { collapse, dead, deadReady, noHls } from './health'
import { t } from './i18n.svelte'
import { rzFetch } from './session'

const SERVERS = ['de1', 'nl1', 'at1', 'de2', 'fi1'].map((s) => `https://${s}.api.radio-browser.info`)
const COMMON = 'hidebroken=true&order=clickcount&reverse=true'
let servers = [...SERVERS].sort(() => Math.random() - 0.5)
const memo = new Map<string, Promise<unknown>>()

async function api<T>(path: string, ttlMs = 0): Promise<T> {
  const key = 'rb:' + path
  if (ttlMs > 0) {
    try {
      const c = JSON.parse(localStorage.getItem(key) || 'null')
      if (c && Date.now() - c.t < ttlMs) return c.v as T
    } catch { /* nėra */ }
  }
  let last: unknown
  for (const host of [...servers]) {
    const ctl = new AbortController()
    const timer = setTimeout(() => ctl.abort(), 8000)
    try {
      const r = await fetch(host + path, { signal: ctl.signal })
      if (!r.ok) throw new Error('HTTP ' + r.status)
      const v = (await r.json()) as T
      if (ttlMs > 0) try { localStorage.setItem(key, JSON.stringify({ t: Date.now(), v })) } catch { /* pilna */ }
      return v
    } catch (e) {
      last = e
      servers = [...servers.filter((h) => h !== host), host] // nepavykęs – į galą
    } finally {
      clearTimeout(timer)
    }
  }
  // Senas kešas geriau nei nieko.
  try {
    const c = JSON.parse(localStorage.getItem(key) || 'null')
    if (c) return c.v as T
  } catch { /* nėra */ }
  throw last
}

function once<T>(key: string, f: () => Promise<T>): Promise<T> {
  let p = memo.get(key) as Promise<T> | undefined
  if (!p) {
    p = f().catch((e) => { memo.delete(key); throw e })
    memo.set(key, p)
  }
  return p
}

const q = encodeURIComponent
const HOUR = 3600_000

export const top = (limit = 60) =>
  once('top' + limit, async () => catalog(await ready(api<RB[]>(`/json/stations/search?${COMMON}&limit=${limit * 2}`, 6 * HOUR))).slice(0, limit))

export const byCountry = (code: string, limit = 120) =>
  once('c' + code + limit, async () =>
    catalog(await ready(api<RB[]>(`/json/stations/search?countrycode=${q(code)}&${COMMON}&limit=${limit}`, 12 * HOUR))))

export const byTag = (tag: string, limit = 120) =>
  once('t' + tag + limit, async () =>
    catalog(await ready(api<RB[]>(`/json/stations/bytagexact/${q(tag)}?${COMMON}&limit=${limit}`, 12 * HOUR))))

export async function search(text: string, limit = 80): Promise<Station[]> {
  const [byName, byTagName] = await ready(Promise.all([
    api<RB[]>(`/json/stations/search?name=${q(text)}&${COMMON}&limit=${limit * 2}`), // su atsarga – dubliai iškris
    text.length >= 3 ? api<RB[]>(`/json/stations/search?tag=${q(text.toLowerCase())}&${COMMON}&limit=30`).catch(() => []) : [],
  ]))
  const names = catalog(byName).slice(0, limit)
  const seen = new Set(names.map((s) => s.uuid))
  return collapse([...names, ...parse(byTagName).filter((s) => listed(s) && !seen.has(s.uuid))])
}

export const countries = () =>
  once('countries', async () => {
    const raw = await api<{ iso_3166_1: string; stationcount: number }[]>('/json/countries', 7 * 24 * HOUR)
    const m = new Map<string, number>()
    for (const c of raw) {
      const code = (c.iso_3166_1 || '').toUpperCase()
      if (code.length === 2 && c.stationcount > 0) m.set(code, (m.get(code) || 0) + c.stationcount)
    }
    return [...m].map(([code, count]) => ({ code, count })).sort((a, b) => b.count - a.count) as Country[]
  })

export async function station(uuid: string): Promise<Station | undefined> {
  const raw = await api<RB[]>(`/json/stations/byuuid/${q(uuid)}`)
  return parse(raw)[0]
}

/** Radio Browser prašo pažymėti kiekvieną paleidimą (populiarumo statistika). */
export function click(uuid: string) {
  api(`/json/url/${q(uuid)}`).catch(() => {})
}

// ------------------------------------------------------------------ apdorojimas

interface RB {
  stationuuid: string; name: string; url: string; url_resolved: string; countrycode: string; codec: string
  bitrate: number; tags: string; clickcount: number; favicon: string; homepage: string; lastcheckok?: number; hls?: number
}

export function parse(a: RB[]): Station[] {
  const out: Station[] = []
  for (const o of a) {
    const url = (o.url_resolved || o.url || '').trim()
    const name = (o.name || '').trim().replace(/\s+/g, ' ')
    if (!name || !/^https?:\/\//.test(url) || !o.stationuuid || o.lastcheckok === 0) continue
    out.push({
      uuid: o.stationuuid,
      name,
      url,
      country: (o.countrycode || '').toUpperCase(),
      codec: /^unknown$/i.test(o.codec || '') ? '' : o.codec || '',
      bitrate: o.bitrate || 0,
      tags: (o.tags || '').split(',').map((t) => t.trim().toLowerCase()).filter(Boolean),
      clicks: o.clickcount || 0,
      favicon: (o.favicon || '').trim().startsWith('http') ? o.favicon.trim() : '',
      homepage: o.homepage || '',
      variants: [],
    })
  }
  return dedupe(out)
}

const norm = (s: string) => s.toUpperCase().replace(/[^\p{L}\p{N}]/gu, '')
export const domain = (u: string) =>
  u.replace(/^\w+:\/\//, '').split('/')[0].split(':')[0].toLowerCase().split('.').slice(-2).join('.')

export function dedupe(list: Station[]): Station[] {
  const seenUrl = new Set<string>()
  const groups = new Map<string, Station[]>()
  for (const s of [...list].sort((a, b) => b.clicks - a.clicks)) {
    const k = s.url.replace(/^\w+:\/\//, '').replace(/\/+$/, '').toLowerCase()
    if (seenUrl.has(k)) continue
    seenUrl.add(k)
    const g = s.country + ':' + norm(s.name)
    if (!groups.has(g)) groups.set(g, [])
    groups.get(g)!.push(s)
  }
  return [...groups.values()].map((g) => {
    const main = g[0]
    const same = g.filter((s) => s === main || domain(s.url) === domain(main.url) || (main.favicon && s.favicon === main.favicon))
    return same.length < 2 ? main : { ...main, variants: same.slice(0, 8).map(({ url, codec, bitrate }) => ({ url, codec, bitrate })) }
  })
}

export const isHls = (s: Stream) => /hls/i.test(s.codec) || /\.m3u8(\?|$)/i.test(s.url)

// HLS (.m3u8): nuo serverio 0.9.15 groja per serverį (segmentai ADTS/MP3 → ištisinis srautas, 2026-12-11). Serveris
// nemoka MPEG-TS / fMP4 segmentų – tokias jis prisimena (`noHls`), ir jos groja tik naršyklė pati. Patikimai – tik
// Apple (Safari, visos iOS naršyklės); Chrome 156 canPlayType atsako „maybe“, bet SomaFM HLS meta NotSupportedError
// (patikrinta 2026-12-04), Firefox – ne. Tokios stotys (jei neturi kito srauto) sąrašuose nerodomos. Bibliotekoje lieka, bet pažymėtos – jas groja Android.
const ua = typeof navigator !== 'undefined' ? navigator.userAgent : ''
const apple = /iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && /Safari\//.test(ua) && !/Chrome|Chromium|Edg|Firefox|OPR/.test(ua))
export const canHls = apple && typeof document !== 'undefined' && document.createElement('audio').canPlayType('application/vnd.apple.mpegurl') !== ''
export const playable = (st: Station) =>
  qualityOrder(st).some((v) => !isHls(v) || (canHls && v.url.startsWith('https://')) || (!noHls.has(st.uuid) && /^https?:\/\//.test(v.url)))
/** Katalogo sąrašams: naršyklė gali groti ir serveris nežino, kad stotis neveikia. */
const listed = (st: Station) => playable(st) && !dead.has(st.uuid)
/** Radio Browser atsakymas → rodomas sąrašas: be neveikiančių, ta pati radija – vieną kartą. */
const catalog = (a: RB[]) => collapse(parse(a).filter(listed))
const ready = <T>(p: Promise<T>) => Promise.all([p, deadReady]).then(([v]) => v)
export const notHere = () => t('Ši stotis naršyklėje negroja – klausyk Android programoje', 'This station doesn’t play in the browser – listen in the Android app')

/** Kokybės eilė kaip Android Quality.kt: bitrate (nežinomas → 96, HLS → -1), lygūs – populiarumo tvarka. */
export function qualityOrder(st: Station): Stream[] {
  const v: Stream[] = st.variants.length ? st.variants : [{ url: st.url, codec: st.codec, bitrate: st.bitrate }]
  const score = (s: Stream) => (isHls(s) ? -1 : s.bitrate > 0 ? s.bitrate : 96)
  const seen = new Set<string>()
  return v
    .filter((s) => !seen.has(s.url) && !!seen.add(s.url))
    .map((s, i) => ({ s, i }))
    .sort((a, b) => score(b.s) - score(a.s) || a.i - b.i)
    .map((x) => x.s)
}

/** Stotys pagal uuid, ta pačia tvarka (nerastos praleidžiamos). */
export async function byUuids(ids: string[]): Promise<Station[]> {
  if (!ids.length) return []
  const raw = await api<RB[]>(`/json/stations/byuuid?uuids=${ids.map(q).join(',')}`)
  const m = new Map(parse(raw).map((s) => [s.uuid, s]))
  return ids.map((id) => m.get(id)).filter((s): s is Station => !!s)
}

// ------------------------------------------------------------------ RadioZA populiariausios (mūsų serverio statistika)

export type Period = 'day' | 'week' | 'month'
export interface TopEntry { id: string; name?: string; country?: string; listens: number; hours: number }
export interface Top { period: Period; from: string; to: string; minMinutes: number; stations: TopEntry[] }
export interface Ranked { station: Station; listens: number; hours: number }

/** Populiariausios RadioZA platformoje: klausymai (≥ 10 min) iš serverio, stočių duomenys – iš Radio Browser. */
export const radiozaTop = (period: Period, limit = 50) =>
  once(`rztop:${period}:${limit}:${Math.floor(Date.now() / 120_000)}`, async () => {
    const r = await rzFetch(`/v1/top?period=${period}&limit=${limit}`)
    if (!r.ok) throw new Error('HTTP ' + r.status)
    const top = (await r.json()) as Top
    const st = new Map((await byUuids(top.stations.map((e) => e.id))).map((s) => [s.uuid, s]))
    const ranked: Ranked[] = top.stations.flatMap((e) => {
      const s = st.get(e.id)
      return s && listed(s) ? [{ station: s, listens: e.listens, hours: e.hours }] : []
    })
    return { top, ranked }
  })
