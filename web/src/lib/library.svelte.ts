import type { Station } from './api'
import { rzFetch, session } from './session'
import { t } from './i18n.svelte'

// Biblioteka (mėgstamos, grojaraščiai, neseniai klausytos) – kaip serverio paskyroje (docs/accounts.md): kiekvienas
// įrašas su pakeitimo laiku t; ištrynimas – irgi įrašas (del). Prisijungus įrenginio biblioteka sujungiama su
// paskyros, toliau kiekvienas pakeitimas siunčiamas serveriui, o atsakymas (sujungta) perimamas.

/** Stotis tokiu formatu, kokį saugo Android programa (Radio Browser laukai) – serveryje bendras. */
interface SJ {
  stationuuid: string; name: string; url_resolved: string; countrycode: string; codec: string; bitrate: number
  tags: string; clickcount: number; favicon: string; homepage?: string; variants?: { url: string; codec: string; bitrate: number }[]
}
interface Fav { t: number; del?: boolean; station?: SJ }
interface Pl { t: number; del?: boolean; name?: string; created?: number; stations?: SJ[]; public?: boolean }
interface Fol { t: number; del?: boolean }
interface Rec { t: number; station: SJ }
export interface Doc { favorites: Record<string, Fav>; playlists: Record<string, Pl>; recent: Record<string, Rec>; follows: Record<string, Fol> }
export interface Playlist { id: string; name: string; created: number; stations: Station[]; public: boolean }

const KEY = 'rz.lib'
const RECENT_MAX = 50

const toSJ = (s: Station): SJ => ({
  stationuuid: s.uuid, name: s.name, url_resolved: s.url, countrycode: s.country, codec: s.codec, bitrate: s.bitrate,
  tags: s.tags.join(','), clickcount: s.clicks, favicon: s.favicon, homepage: s.homepage,
  ...(s.variants.length ? { variants: s.variants } : {}),
})
export const fromSJ = (j: SJ): Station => ({
  uuid: j.stationuuid, name: j.name || '', url: j.url_resolved || '', country: (j.countrycode || '').toUpperCase(), codec: j.codec || '',
  bitrate: j.bitrate || 0, tags: (j.tags || '').split(',').map((t) => t.trim()).filter(Boolean), clicks: j.clickcount || 0,
  favicon: j.favicon || '', homepage: j.homepage || '', variants: j.variants || [],
})

const empty = (): Doc => ({ favorites: {}, playlists: {}, recent: {}, follows: {} })

function load(): Doc {
  try {
    const d = JSON.parse(localStorage.getItem(KEY) || 'null')
    if (d && d.favorites) return { ...empty(), ...d }
  } catch { /* sugadintas */ }
  // Perkėlimas iš ankstesnio formato (rz.fav, rz.recent – naujausia pirma).
  const d = empty()
  const old = (k: string): Station[] => { try { return JSON.parse(localStorage.getItem(k) || '[]') } catch { return [] } }
  const now = Date.now()
  old('rz.fav').forEach((s, i) => (d.favorites[s.uuid] = { t: now - i, station: toSJ(s) }))
  old('rz.recent').forEach((s, i) => (d.recent[s.uuid] = { t: now - i, station: toSJ(s) }))
  return d
}

/** LWW sujungimas – tas pats kaip serverio accounts.Merge (lygūs – b). */
export function merge(a: Doc, b: Doc): Doc {
  const out = empty()
  for (const k of ['favorites', 'playlists', 'recent', 'follows'] as const) {
    const o = out[k] as Record<string, { t: number }>
    for (const [id, v] of Object.entries(a[k] || {})) o[id] = v
    for (const [id, v] of Object.entries(b[k] || {})) if (!o[id] || v.t >= o[id].t) o[id] = v
  }
  const rec = Object.entries(out.recent).sort((x, y) => y[1].t - x[1].t)
  out.recent = Object.fromEntries(rec.slice(0, RECENT_MAX))
  return out
}

let doc: Doc = load()

export const lib = $state({ favorites: [] as Station[], recent: [] as Station[], playlists: [] as Playlist[], follows: [] as string[] })
// name – rodomas vardas prie viešų grojaraščių; pubPrefix – savo viešų grojaraščių id pradžia (serveris accounts.PublicPrefix)
export const account = $state({ email: '', name: '', pubPrefix: '', checked: false, syncing: false, error: '', synced: 0 })

function derive() {
  lib.favorites = Object.values(doc.favorites).filter((f) => !f.del && f.station).sort((a, b) => b.t - a.t).map((f) => fromSJ(f.station!))
  lib.recent = Object.values(doc.recent).sort((a, b) => b.t - a.t).map((r) => fromSJ(r.station))
  lib.playlists = Object.entries(doc.playlists).filter(([, p]) => !p.del)
    .map(([id, p]) => ({ id, name: p.name || t('Grojaraštis', 'Playlist'), created: p.created || p.t, stations: (p.stations || []).map(fromSJ), public: !!p.public }))
    .sort((a, b) => a.created - b.created)
  lib.follows = Object.entries(doc.follows || {}).filter(([, f]) => !f.del).sort((a, b) => b[1].t - a[1].t).map(([id]) => id)
}
derive()

let version = 0

function commit(sync = true) {
  if (sync) version++
  try { localStorage.setItem(KEY, JSON.stringify(doc)) } catch { /* pilna */ }
  derive()
  if (sync) schedule()
}

// ------------------------------------------------------------------ pakeitimai

// Tik iš reaktyvaus `lib`: anksčiau pirmiausia buvo
// tikrinamas nereaktyvus `doc` – nemėgstamai stočiai `lib.favorites` net nebuvo skaitomas, todėl širdelė
// neatsinaujindavo, kol eilutė nepersipiešdavo dėl kitos priežasties.
export const isFav = (uuid: string) => lib.favorites.some((s) => s.uuid === uuid)

export function toggleFav(s: Station) {
  doc.favorites[s.uuid] = isFav(s.uuid) ? { t: Date.now(), del: true } : { t: Date.now(), station: toSJ(s) }
  commit()
}

export function played(s: Station) {
  doc.recent[s.uuid] = { t: Date.now(), station: toSJ(s) }
  doc = merge(doc, empty()) // apkarpo iki 50
  commit()
}

export function createPlaylist(name?: string): string {
  const now = Date.now()
  const id = 'u' + now
  const n = name?.trim() || t(`Mano grojaraštis #${lib.playlists.length + 1}`, `My playlist #${lib.playlists.length + 1}`)
  doc.playlists[id] = { t: now, name: n.slice(0, 60), created: now, stations: [] }
  commit()
  return id
}

/** Naujas grojaraštis iš jau esamo sąrašo (pvz. visa šalis), kad būtų galima išsivalyti, ko nereikia.
 * Grąžina id. */
export function copyToPlaylist(name: string, stations: Station[]): string {
  const now = Date.now()
  const id = 'u' + now
  const seen = new Set<string>()
  const list = stations.filter((s) => !seen.has(s.uuid) && seen.add(s.uuid)).slice(0, 2000).map(toSJ)
  doc.playlists[id] = { t: now, name: name.replace(/\s+/g, ' ').trim().slice(0, 60) || t(`Mano grojaraštis #${lib.playlists.length + 1}`, `My playlist #${lib.playlists.length + 1}`), created: now, stations: list }
  commit()
  return id
}

function changePl(id: string, f: (p: Pl) => Pl) {
  const p = doc.playlists[id]
  if (!p || p.del) return
  doc.playlists[id] = { ...f(p), t: Date.now() }
  commit()
}

export const renamePlaylist = (id: string, name: string) =>
  changePl(id, (p) => ({ ...p, name: name.replace(/\s+/g, ' ').trim().slice(0, 60) || p.name }))
export const deletePlaylist = (id: string) => { doc.playlists[id] = { t: Date.now(), del: true }; commit() }
export const addToPlaylist = (id: string, s: Station) =>
  changePl(id, (p) => ((p.stations || []).some((x) => x.stationuuid === s.uuid) ? p : { ...p, stations: [...(p.stations || []), toSJ(s)] }))
/** Grąžinti stotį į tą pačią vietą („Atšaukti“ po pašalinimo). */
export const insertIntoPlaylist = (id: string, s: Station, at: number) =>
  changePl(id, (p) => {
    const st = p.stations || []
    if (st.some((x) => x.stationuuid === s.uuid)) return p
    return { ...p, stations: [...st.slice(0, at), toSJ(s), ...st.slice(at)] }
  })
export const removeFromPlaylist = (id: string, uuid: string) =>
  changePl(id, (p) => ({ ...p, stations: (p.stations || []).filter((x) => x.stationuuid !== uuid) }))

// ------------------------------------------------------------------ vieši grojaraščiai (docs/accounts.md)

/** Savo grojaraštis matomas visiems (true) arba tik sau. Serveris jį įtraukia į viešų sąrašą po sinchronizacijos. */
export const setPublic = (id: string, on: boolean) => changePl(id, (p) => ({ ...p, public: on }))
/** Savo grojaraščio viešas id (nuoroda #/p/<id>); be paskyros – tuščias. */
export const publicId = (id: string) => (account.pubPrefix ? `${account.pubPrefix}-${id}` : '')
export const isFollowing = (pid: string) => lib.follows.includes(pid)
/** Sekti kito žmogaus viešą grojaraštį (atsiranda bibliotekoje). */
export function follow(pid: string, on: boolean) {
  doc.follows[pid] = on ? { t: Date.now() } : { t: Date.now(), del: true }
  commit()
}
/** Rodomas vardas prie viešų grojaraščių (ne el. paštas). */
export async function setDisplayName(name: string) {
  const r = await api('/v1/account/name', { name })
  account.name = r.name || ''
}
function signedIn(r: { email: string; name?: string; pubPrefix?: string }) {
  account.email = r.email
  account.name = r.name || ''
  account.pubPrefix = r.pubPrefix || ''
  account.error = ''
}

// ------------------------------------------------------------------ paskyra ir sinchronizacija

let timer = 0
function schedule() {
  if (!account.email) return
  clearTimeout(timer)
  timer = window.setTimeout(sync, 1500)
}

async function api(path: string, body?: unknown): Promise<any> {
  await session
  const r = await rzFetch(path, {
    method: body === undefined ? 'GET' : 'POST', credentials: 'same-origin',
    headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  const j = await r.json().catch(() => ({}))
  if (!r.ok) throw Object.assign(new Error(j.error || t(`Klaida ${r.status}`, `Error ${r.status}`)), { status: r.status })
  return j
}

let inFlight: Promise<void> | null = null
export function sync(): Promise<void> {
  if (!account.email) return Promise.resolve()
  if (inFlight) return inFlight.then(() => sync())
  account.syncing = true
  const sentVersion = version
  inFlight = api('/v1/library', doc)
    .then((server: Doc) => {
      doc = merge({ ...empty(), ...server }, doc) // per užklausą padaryti pakeitimai lieka (naujesni)
      account.error = ''
      account.synced = Date.now()
      commit(false)
      if (version !== sentVersion) schedule() // per užklausą buvo pakeitimų – išsiųsti ir juos
    })
    .catch((e) => {
      if (e.status === 401) { account.email = ''; account.error = t('Sesija baigėsi – prisijunk iš naujo', 'Session expired – please log in again') }
      else account.error = t('Nepavyko sinchronizuoti – bus bandoma vėl', 'Couldn’t sync – will try again')
    })
    .finally(() => { inFlight = null; account.syncing = false })
  return inFlight
}

/** Registracija arba prisijungimas; po jo šios naršyklės biblioteka sujungiama su paskyros. */
export async function signIn(mode: 'login' | 'register', email: string, password: string) {
  signedIn(await api(`/v1/account/${mode}`, { email, password }))
  await sync()
}

/** Slaptažodžio atkūrimo laiškas (atsakymas tas pats, ar paskyra yra, ar ne). */
export async function forgotPassword(email: string) {
  await api('/v1/account/forgot', { email })
}

/** Naujas slaptažodis pagal laiško nuorodą – po to prisijungta (kitur reikės prisijungti iš naujo). */
export async function resetPassword(token: string, password: string) {
  signedIn(await api('/v1/account/reset', { token, password }))
  await sync()
}

/** Atsijungus šios naršyklės biblioteka išvaloma – ji lieka paskyroje. */
export async function signOut() {
  await api('/v1/account/logout', {}).catch(() => {})
  clearLocal()
}

/** Paskyra ištrinama visam laikui (patvirtinama slaptažodžiu; Google Play / BDAR) – tada kaip atsijungus. */
export async function deleteAccount(password: string) {
  await api('/v1/account/delete', { password })
  clearLocal()
}

function clearLocal() {
  account.email = ''
  account.name = ''
  account.pubPrefix = ''
  doc = empty()
  try { localStorage.removeItem('rz.fav'); localStorage.removeItem('rz.recent') } catch { /* nėra */ }
  commit(false)
}

async function init() {
  try {
    signedIn(await api('/v1/account'))
    await sync()
  } catch { /* neprisijungęs */ }
  account.checked = true
}
init()
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') sync() })
setInterval(() => { if (document.visibilityState === 'visible') sync() }, 5 * 60_000)
