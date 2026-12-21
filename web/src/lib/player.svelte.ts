import { canHls, click, isHls, notHere, playable, qualityOrder, station as fetchStation, type Station, type Stream } from './api'
import { logo } from './art'
import { lib, played } from './library.svelte'
import * as live from './live'
import { fetchSongs, LAST_MS, type Song } from './songs'
import { report } from './health'
import { qos, playing as qosPlaying } from './qos'
import { linked } from './router.svelte'
import { hasTitle, viewTitle } from './ssr.svelte'
import { rzFetch, session } from './session'
import { say } from './share.svelte'
import { pathStation, setPath, stationLink } from './link'
import { t } from './i18n.svelte'

// Vienas <audio>. Srautas – per mūsų serverį (/v1/stream, greitas startas iš buferio); nepavykus – tiesiogiai
// (tik https – http puslapyje blokuojamas). Kokybė automatinė kaip Android 0.19: geriausia, o 2 strigimai per
// 2 min. → žemesnė, prisimenama 30 min.

export type State = 'idle' | 'loading' | 'playing' | 'paused' | 'error'

const STALL_WINDOW = 120_000
const STALLS = 2
const LOWERED_MS = 30 * 60_000
const STUCK_MS = 12_000
// Per lėta stotis (pvz. 红河综合广播: serveris gauna 2–10 iš 64 kbps, tiesiogiai – tas pats):
// per 2 min. ≥ 15 s „Jungiamasi…“ → pasakyti, kodėl stringa, ir pasiūlyti kitą stotį. Dingsta po 60 s be strigimų.
const SLOW_WINDOW = 120_000
const SLOW_SEC = 15
const SLOW_CLEAR = 60_000

export const player = $state({
  station: null as Station | null,
  queue: [] as Station[],
  state: 'idle' as State,
  song: '',
  /** Neseniai grotos dainos (naujausia pirma) – „Neseniai grojo“ ir paskutinė žinoma, kol stotis nepasako dabartinės. */
  history: [] as Song[],
  error: '',
  viaRelay: false,
  lowered: false,
  /** Stotis siunčia per lėtai / ilgai neatsako – paaiškinimas grotuve (tuščia – viskas gerai). */
  slow: '',
  kbps: 0,
  listeners: 0,
  volume: num(localStorage.getItem('rz.vol'), 0.8),
  muted: false,
})

const audio = new Audio()
audio.preload = 'none'
audio.volume = player.volume
const on = (t: string, f: () => void) => audio.addEventListener(t, f)

// Serverio sesija (slapukas „rz“) – be jos srautas per serverį neleidžiamas; tada grojama tiesiogiai.
let relayOk = false
session.then((ok) => (relayOk = ok))

let urls: string[] = []
let order: Stream[] = []
let idx = 0
let retries = 0
let stalls: number[] = []
let stuckTimer = 0
let retryTimer = 0
let wasPlaying = false
let playedThis = false // ši stotis po paspaudimo jau grojo (būklės pranešimui)
// Kokybės pranešimams (lib/qos.ts): paspaudimo laikas (iki garso), strigimo pradžia, ar strigus jungtasi iš naujo.
let clickAt = 0
let stallAt = 0
let stallRestart = false

/** Strigimas baigėsi (grojama vėl, sustabdyta ar perjungta) – pranešti jo trukmę. */
function endStall(st: Station | null, restart = stallRestart) {
  if (stallAt && st) qos(st, 'stall', { ms: Date.now() - stallAt, relay: urls[idx]?.startsWith('/v1/'), restart })
  stallAt = 0
  stallRestart = false
}

const abs = (u: string) => new URL(u, location.href).href
const relayUrl = (st: Station, v: Stream) => `/v1/stream/${encodeURIComponent(st.uuid)}?u=${encodeURIComponent(v.url)}`

function num(v: string | null, d: number) {
  const n = v == null ? NaN : Number(v)
  return Number.isFinite(n) ? Math.min(1, Math.max(0, n)) : d
}

// ------------------------------------------------------------------ žemesnės kokybės atmintis

type Low = Record<string, { url: string; until: number }>
function lowMap(): Low {
  try { return JSON.parse(localStorage.getItem('rz.low') || '{}') } catch { return {} }
}
function setLow(uuid: string, url: string | null) {
  const m = lowMap()
  const now = Date.now()
  for (const k in m) if (m[k].until < now) delete m[k]
  if (url) m[uuid] = { url, until: now + LOWERED_MS }
  else delete m[uuid]
  try { localStorage.setItem('rz.low', JSON.stringify(m)) } catch { /* pilna */ }
}

/** Eilė: nuo dabartinės (ar prisimintos žemesnės) kokybės žemyn, tada aukštesnės; kiekvienam – serveris, tada tiesiogiai. */
function candidates(st: Station): string[] {
  order = qualityOrder(st)
  const low = lowMap()[st.uuid]
  let from = low && low.until > Date.now() ? order.findIndex((v) => v.url === low.url) : 0
  if (from < 0) from = 0
  const seq = [...order.slice(from), ...order.slice(0, from).reverse()]
  const out: string[] = []
  for (const v of seq) {
    // HLS – irgi per serverį (0.9.15 skaito ADTS/MP3 segmentus; MPEG-TS → 409, tada tiesiogiai, jei naršyklė moka).
    if (relayOk) out.push(relayUrl(st, v))
    if (v.url.startsWith('https://') && (!isHls(v) || canHls)) out.push(v.url)
  }
  return [...new Set(out)]
}

/** Srautas, kurį per serverį grotuvas bandytų pirmą (kaip candidates(), be šalutinių efektų) – jį ir šildome. */
function firstRelayVariant(st: Station): Stream | undefined {
  const ord = qualityOrder(st)
  const low = lowMap()[st.uuid]
  if (low && low.until > Date.now()) {
    const v = ord.find((x) => x.url === low.url)
    if (v) return v
  }
  return ord[0]
}

function variantOf(u: string): Stream | undefined {
  let orig = u
  if (u.includes('/v1/stream/')) orig = new URL(u, location.href).searchParams.get('u') || u
  return order.find((v) => v.url === orig)
}

// ------------------------------------------------------------------ po puslapio atnaujinimo – ta pati stotis

// Paskutinė stotis ir ar ji grojo (rz.now). Atnaujinus puslapį ji vėl grotuve; jei grojo – bandoma groti toliau
// (naršyklė gali neleisti groti be paspaudimo – tada lieka ▶).
const NOW = 'rz.now'
function remember() {
  try {
    if (!player.station) return
    const on = player.state === 'playing' || player.state === 'loading'
    // eilė irgi – kad po perkrovimo ⏭ / ⏮ eitų per tą patį sąrašą (iki 300 stočių)
    const queue = player.queue.length > 1 && player.queue.length <= 300 ? player.queue : undefined
    localStorage.setItem(NOW, JSON.stringify({ station: player.station, playing: on, song: player.song, t: Date.now(), queue }))
  } catch { /* pilna */ }
}
addEventListener('pagehide', remember)
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'hidden') remember() })

function restore() {
  if (linked) { openLinked(linked); return }
  let saved: { station: Station; playing: boolean; song?: string; t: number; queue?: Station[] } | null = null
  try { saved = JSON.parse(localStorage.getItem(NOW) || 'null') } catch { /* sugadintas */ }
  if (!saved?.station?.uuid || !saved.station.variants) return
  player.station = saved.station
  const q = Array.isArray(saved.queue) ? saved.queue.filter((s) => s?.uuid && Array.isArray(s.variants)) : []
  player.queue = q.some((s) => s.uuid === saved!.station.uuid) ? q : [saved.station]
  player.state = 'paused'
  player.song = typeof saved.song === 'string' ? saved.song : ''
  meta()
  // Tęsti tik perkrovus (F5, „Atnaujinti“) ar grįžus atgal; naujai atidarius – be automatinio grojimo.
  const nav = (performance.getEntriesByType('navigation')[0] as PerformanceNavigationTiming | undefined)?.type
  if (saved.playing && Date.now() - saved.t < 12 * 3600_000 && (nav === 'reload' || nav === 'back_forward')) {
    retries = 0
    start()
  }
}

/** Atidaryta kito žmogaus stoties nuoroda – ta stotis paruošiama grotuve (be automatinio grojimo). */
async function openLinked(id: string) {
  const st = await fetchStation(id).catch(() => undefined)
  if (!st || player.station) return
  player.station = st
  player.queue = [st]
  player.state = 'paused'
  meta()
}

// Adreso kelias – grojanti stotis (/lt/relax-fm-lietuva, lib/link.ts), kad nuorodą būtų galima nukopijuoti iš adreso
// juostos. # rodinys lieka; „#/s/<grojančios uuid>“ sutrumpinamas į „#/s“, „#/“ – į nieką.
let syncN = 0
async function syncUrl() {
  const st = player.station
  if (!st) return
  const n = ++syncN
  const path = await stationLink(st)
  if (n !== syncN || player.station !== st) return
  let hash = location.hash
  const m = hash.match(/^#\/s(?:\/([0-9a-fA-F-]{36}))?\/?$/)
  if (m) {
    const id = (m[1] || pathStation()).toLowerCase()
    if (id) hash = id === st.uuid ? '#/s' : `#/s/${id}`
  }
  if (hash === '#' || hash === '#/') hash = ''
  setPath(path, st.uuid, hash)
}
$effect.root(() => { $effect(() => { void player.station?.uuid; syncUrl() }) })
addEventListener('hashchange', syncUrl)

// ------------------------------------------------------------------ valdymas

export async function play(st: Station, queue?: Station[]) {
  if (queue) player.queue = queue.filter((s) => s.uuid === st.uuid || playable(s))
  else if (!player.queue.some((s) => s.uuid === st.uuid)) player.queue = [st]
  const same = player.station?.uuid === st.uuid
  endStall(player.station, true)
  clickAt = Date.now()
  player.station = st
  if (!same) {
    playedThis = false
    resetSlow()
    player.song = ''
    player.kbps = 0
    player.listeners = 0
  }
  retries = 0
  stalls = []
  await start()
  remember()
  played(st)
  click(st.uuid)
}

async function start() {
  const st = player.station
  if (!st) return
  clearTimers()
  if (stallAt) stallRestart = true
  player.state = 'loading'
  player.error = ''
  await session
  if (player.station !== st) return
  live.follow(relayOk ? st.uuid : '', onNow)
  player.history = histOf.get(st.uuid) || []
  loadHistory(st)
  warmQueue(st)
  urls = candidates(st)
  idx = 0
  meta()
  if (!urls.length) return fail(notHere())
  tryUrl()
}

function tryUrl() {
  const u = urls[idx]
  audio.src = u
  audio.play().catch((e: DOMException) => {
    if (audio.src !== abs(u)) return // jau perjungta
    if (e.name === 'NotAllowedError') { stopAudio(); player.state = 'paused'; resumeOnTouch() } // naršyklė neleido automatiškai
  })
}

// Perkrovus puslapį (pvz. „Atnaujinti“) Firefox be paspaudimo groti neleidžia – srautas serveryje dar laukia (hub 20 min,
// naujam klausytojui 12 s buferio, todėl tęsiasi beveik ten, kur nutrūko). Tęsti per pirmą paspaudimą ar klavišą bet kur.
// Po įvykio palaukiama – jei paspaustas ▶ ar kita stotis,
// tai jau padaryta ir antrą kartą nejungiama.
let touchWait = false
function resumeOnTouch() {
  if (touchWait) return
  touchWait = true
  const st = player.station
  say(/Firefox\//.test(navigator.userAgent)
    ? t('Firefox perkrovus neleidžia groti be paspaudimo – spausk bet kur. Kad grotų iškart: adreso juostoje 🔒 → Automatinis grojimas → Leisti garsą ir vaizdą',
      'After a reload Firefox won’t play without a click – click anywhere. To play right away: 🔒 in the address bar → Autoplay → Allow Audio and Video')
    : t('Naršyklė neleido groti automatiškai – spausk bet kur, ir grojimas tęsis', 'The browser blocked autoplay – click anywhere to keep listening'), 12000)
  const go = (e: Event) => {
    if (e instanceof KeyboardEvent && (e.key === 'Escape' || e.key === 'Tab')) return
    removeEventListener('pointerup', go, true)
    removeEventListener('keydown', go, true)
    touchWait = false
    setTimeout(() => { if (player.state === 'paused' && player.station === st && st) play(st) }, 0)
  }
  addEventListener('pointerup', go, true)
  addEventListener('keydown', go, true)
}

function next() {
  if (++idx < urls.length) return tryUrl()
  if (retries < 3 && navigator.onLine) {
    const wait = [1000, 3000, 6000][retries++]
    player.state = 'loading'
    retryTimer = window.setTimeout(start, wait)
    return
  }
  // Tik HLS stotis be naršyklės HLS: gal serveris šio formato nemoka (MPEG-TS) – ne „neveikia“ (Android ją groja).
  const hlsOnly = !!player.station && !canHls && qualityOrder(player.station).every(isHls)
  if (navigator.onLine && player.station && !playedThis && !hlsOnly) report(player.station.uuid, false)
  if (navigator.onLine && player.station) qos(player.station, 'fail')
  stallAt = clickAt = 0
  fail(!navigator.onLine ? t('Nėra interneto ryšio', 'No internet connection') : hlsOnly && !playedThis ? notHere() : t('Stotis šiuo metu negroja', 'This station isn’t playing right now'))
}

function fail(why: string) {
  stopAudio()
  player.state = 'error'
  player.error = why
}

export function pause() {
  // Tiesioginiam radijui pauzė = sustabdyti srautą; paleidus vėl – nuo dabar, ne nuo seno buferio.
  endStall(player.station)
  clickAt = 0
  stopAudio()
  resetSlow()
  player.state = player.station ? 'paused' : 'idle'
}

export function toggle() {
  if (!player.station) return
  if (player.state === 'playing' || player.state === 'loading') pause()
  else play(player.station)
}

// ⏭ / ⏮ (ir klaviatūros medijos klavišai): eilėje viena stotis (pvz. po perkrovimo iki 2026-12-11, svetima nuoroda) –
// „kita“ būdavo ta pati stotis, ir ji tik persijungdavo iš naujo.
// Tada eilė – mėgstamos (jei stotis tarp jų), kitaip neseniai klausytos, kitaip mėgstamos.
export function skip(dir: 1 | -1) {
  const cur = player.station
  if (!cur) return
  if (player.queue.filter((s) => s.uuid !== cur.uuid).length === 0) {
    const ok = (l: Station[]) => l.filter((s) => s.uuid === cur.uuid || playable(s))
    const fav = ok(lib.favorites), rec = ok(lib.recent)
    const has = (l: Station[]) => l.some((s) => s.uuid === cur.uuid)
    const q = has(fav) && fav.length > 1 ? fav : rec.length > 1 ? (has(rec) ? rec : [cur, ...rec]) : fav.length ? (has(fav) ? fav : [cur, ...fav]) : []
    if (q.length > 1) player.queue = q
  }
  const q = player.queue
  if (!q.length) return
  const i = q.findIndex((s) => s.uuid === cur.uuid)
  play(q[(i + dir + q.length) % q.length])
}

export function setVolume(v: number) {
  player.volume = Math.min(1, Math.max(0, v))
  player.muted = player.volume === 0
  audio.volume = player.volume
  audio.muted = false
  try { localStorage.setItem('rz.vol', String(player.volume)) } catch { /* pilna */ }
}

export function toggleMute() {
  player.muted = !player.muted
  audio.muted = player.muted
}

function stopAudio() {
  if (player.station) qosPlaying(player.station, false)
  clearTimers()
  audio.pause()
  audio.removeAttribute('src')
  audio.load()
}

function clearTimers() {
  clearTimeout(stuckTimer)
  clearTimeout(retryTimer)
}

// ------------------------------------------------------------------ <audio> įvykiai

const current = () => audio.src !== '' && audio.src === abs(urls[idx] || '')

on('playing', () => {
  if (!current()) return
  clearTimeout(stuckTimer)
  player.state = 'playing'
  wasPlaying = true
  playedThis = true
  report(player.station!.uuid, true)
  retries = 0
  const u = urls[idx]
  player.viaRelay = u.startsWith('/v1/')
  qosPlaying(player.station!, true)
  if (clickAt) qos(player.station!, 'start', { ms: Date.now() - clickAt, relay: player.viaRelay })
  clickAt = 0
  endStall(player.station)
  const v = variantOf(u)
  player.lowered = !!v && order.indexOf(v) > 0
  if (v && order.indexOf(v) === 0) setLow(player.station!.uuid, null)
})

on('error', () => {
  if (!current() || player.state === 'paused') return
  if (player.state === 'playing' && player.station) {
    // Grojo ir nutrūko – iš naujo nuo to paties srauto (serveris laiko buferį, startas greitas).
    stalled()
    return
  }
  next()
})

on('waiting', () => {
  if (!current() || player.state !== 'playing') return
  player.state = 'loading'
  stalled()
})

on('ended', () => {
  if (current() && player.station) start()
})

function stalled() {
  const now = Date.now()
  if (player.station) qosPlaying(player.station, false)
  if (!stallAt) { stallAt = now; stallRestart = false }
  stalls = [...stalls.filter((t) => now - t < STALL_WINDOW), now]
  const v = variantOf(urls[idx])
  const pos = v ? order.indexOf(v) : -1
  if (stalls.length >= STALLS && pos >= 0 && pos < order.length - 1 && player.station) {
    // Stringa – žemesnė kokybė.
    setLow(player.station.uuid, order[pos + 1].url)
    qos(player.station, 'lower', { relay: urls[idx]?.startsWith('/v1/') })
    stalls = []
    start()
    return
  }
  clearTimeout(stuckTimer)
  stuckTimer = window.setTimeout(() => {
    if (player.state === 'loading' && player.station) start()
  }, audio.error ? 500 : STUCK_MS)
}

// ------------------------------------------------------------------ per lėta stotis

let waitTicks: number[] = [] // sekundės, kai grotuvas laukė duomenų („Jungiamasi…“)
let lastWait = 0

function resetSlow() {
  waitTicks = []
  lastWait = 0
  player.slow = ''
}

/** Paaiškinimas: serverio išmatuotas greitis (SSE kbps) prieš srauto bitrate, jei žinomas. */
function slowText(): string {
  const need = variantOf(urls[idx] || '')?.bitrate || player.station?.bitrate || 0
  const got = player.kbps
  if (need > 0 && got > 0 && got < need * 0.8) return t(`Stotis siunčia per lėtai (${got} iš ${need} kbps)`, `Station is streaming too slowly (${got} of ${need} kbps)`)
  return playedThis ? t('Stotis siunčia per lėtai – garsas trūkinėja', 'Station is streaming too slowly – audio keeps cutting out') : t('Stotis ilgai neatsako', 'Station is taking too long to respond')
}

setInterval(() => {
  const now = Date.now()
  if (!player.station) return
  if (player.state === 'loading' && navigator.onLine) {
    lastWait = now
    waitTicks = [...waitTicks.filter((t) => now - t < SLOW_WINDOW), now]
    if (waitTicks.length >= SLOW_SEC) player.slow = slowText()
  } else if (player.slow && player.state === 'playing' && now - lastWait > SLOW_CLEAR) {
    resetSlow()
  }
}, 1000)

addEventListener('online', () => {
  if (player.station && (player.state === 'error' || player.state === 'loading') && wasPlaying) start()
})

// ------------------------------------------------------------------ „kas groja“, šildymas, Media Session

// Dainų istorija: paleidus stotį ir kaskart pasikeitus dainai (serveris ją įrašo prieš pranešdamas).
const histOf = new Map<string, Song[]>()
function loadHistory(st: Station) {
  if (!relayOk) return
  fetchSongs(st.uuid).then((h) => {
    histOf.set(st.uuid, h)
    if (player.station?.uuid === st.uuid) player.history = h
  })
}

/** Paskutinė žinoma daina, kai stotis dabartinės dar nepasakė (pvz. „0R - …“ – tik prasidėjus kitai dainai). */
export function lastSong(): Song | null {
  const h = player.history[0]
  return !player.song && h && Date.now() - h.t < LAST_MS ? h : null
}

function onNow(n: live.Now) {
  // Sustabdžius paliekama paskutinė grojusi daina (kad būtų galima pasižiūrėti, nusifotografuoti).
  const frozen = player.state === 'paused' || player.state === 'error'
  const was = player.song
  if (!frozen) player.song = n.title || ''
  if (n.title && n.title !== was && player.station) loadHistory(player.station)
  player.kbps = n.kbps
  player.listeners = n.listeners
  meta()
}

// Eilės šildymas:
// perjungus stotį serveris pradeda laikyti 3 kitas ir 1 ankstesnę – būtent tą kokybės variantą,
// kurį grotuvas gros. Tik perjungus (ne kas kartą prisijungiant iš naujo); ilgai klausant – nebešildoma (10 min).
let warmedFor = ''
let warmedAt = 0
function warmQueue(st: Station) {
  const q = player.queue
  if (!relayOk || q.length < 2) return
  if (warmedFor === st.uuid && Date.now() - warmedAt < 60_000) return
  warmedFor = st.uuid
  warmedAt = Date.now()
  const i = q.findIndex((s) => s.uuid === st.uuid)
  if (i < 0) return
  const seen = new Set([st.uuid])
  const stations: { id: string; u?: string }[] = []
  for (const d of [1, 2, 3, -1]) {
    const s = q[(i + d + q.length) % q.length]
    if (seen.has(s.uuid)) continue
    seen.add(s.uuid)
    const v = firstRelayVariant(s)
    if (v) stations.push({ id: s.uuid, u: v.url })
  }
  if (!stations.length) return
  rzFetch('/v1/warm', {
    method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ min: 10, stations }),
  }).catch(() => {})
}

function meta() {
  const st = player.station
  if (!('mediaSession' in navigator) || !st) return
  const art = logo(st.favicon)
  navigator.mediaSession.metadata = new MediaMetadata({
    title: player.song || st.name,
    artist: player.song ? st.name : 'RadioZA',
    album: 'RadioZA',
    artwork: art ? [{ src: art, sizes: '256x256' }] : [{ src: '/favicon.svg', sizes: '512x512', type: 'image/svg+xml' }],
  })
}

if ('mediaSession' in navigator) {
  const ms = navigator.mediaSession
  const set = (a: MediaSessionAction, f: () => void) => { try { ms.setActionHandler(a, f) } catch { /* nepalaikoma */ } }
  set('play', () => player.station && play(player.station))
  set('pause', pause)
  set('stop', pause)
  set('nexttrack', () => skip(1))
  set('previoustrack', () => skip(-1))
}

$effect.root(() => {
  $effect(() => {
    if ('mediaSession' in navigator)
      navigator.mediaSession.playbackState = player.state === 'playing' || player.state === 'loading' ? 'playing' : player.state === 'paused' ? 'paused' : 'none'
    // Paieška pavadinimą ima iš atidaryto puslapio – kol negroja, lieka serverio parinktas (lib/ssr.svelte.ts).
    const plays = player.state === 'playing' || player.state === 'loading'
    document.title = player.station && player.state !== 'idle' && (plays || !hasTitle())
      ? `${player.song ? player.song + ' · ' : ''}${player.station.name} – RadioZA`
      : viewTitle()
  })
})

restore()

/** Geek režimui (lib/geek.svelte.ts): kiek garso naršyklė jau turi į priekį ir ar grojama per serverį. */
export function audioStats(): { ahead: number; relay: boolean } {
  let ahead = 0
  const b = audio.buffered
  const t = audio.currentTime
  for (let i = 0; i < b.length; i++) if (b.start(i) <= t + 0.5 && b.end(i) >= t) ahead = Math.max(ahead, b.end(i) - t)
  return { ahead, relay: audio.src.includes('/v1/stream/') }
}
