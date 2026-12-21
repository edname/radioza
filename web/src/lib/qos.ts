import type { Station } from './api'
import { rzFetch, session } from './session'

// Ką patyrė klausytojas (serveris: POST /v1/qos, docs/server.md „Statistics and privacy“): kiek laukta iki garso, strigimai ir jų trukmė, kokybės
// sumažinimai, pasidavimai ir kiek grota (strigimų dažniui). Tik stoties sumos – klausytojo id serveris nesaugo.

let accId = ''
let accSec = 0 // sukaupta grojimo laiko, s (dar neišsiųsta)
let since = 0 // kada pradėjo groti (ms), 0 – dabar negroja

function take(id: string): number {
  if (since && accId === id) {
    const now = Date.now()
    accSec += (now - since) / 1000
    since = now
  }
  if (accId !== id) return 0
  const s = Math.min(900, Math.floor(accSec))
  accSec -= s
  return s
}

function url(id: string, ev: string, p: Record<string, string | number | undefined>): string {
  const q = new URLSearchParams({ id, ev })
  for (const [k, v] of Object.entries(p)) if (v !== undefined && v !== '') q.set(k, String(v))
  const sec = take(id)
  if (sec > 0) q.set('sec', String(sec))
  return `/v1/qos?${q}`
}

function send(u: string, beacon = false) {
  if (beacon && navigator.sendBeacon) {
    navigator.sendBeacon(u)
    return
  }
  session.then((ok) => { if (ok) rzFetch(u, { method: 'POST', credentials: 'same-origin', keepalive: true }).catch(() => {}) })
}

/** Įvykis: start (ms nuo paspaudimo), stall (ms strigo; restart – jungtasi iš naujo), lower, fail. */
export function qos(st: Station, ev: 'start' | 'stall' | 'lower' | 'fail', p: { ms?: number; relay?: boolean; restart?: boolean } = {}) {
  send(url(st.uuid, ev, {
    ms: p.ms === undefined ? undefined : Math.max(0, Math.min(600_000, Math.round(p.ms))),
    via: p.relay === undefined ? undefined : p.relay ? 'r' : 'd',
    restart: p.restart ? 1 : undefined,
    name: ev === 'start' || ev === 'fail' ? st.name.slice(0, 80) : undefined,
    cc: ev === 'start' || ev === 'fail' ? st.country : undefined,
  }))
}

/** Grojimo laikas: groja (true) / nebegroja (false). Pasikeitus stočiai – senosios laikas išsiunčiamas. */
export function playing(st: Station, on: boolean) {
  if (accId && accId !== st.uuid) flush()
  if (accId !== st.uuid) { accId = st.uuid; accSec = 0; since = 0 }
  if (on && !since) since = Date.now()
  if (!on && since) { accSec += (Date.now() - since) / 1000; since = 0 }
}

function flush(beacon = false) {
  if (!accId) return
  const sec = take(accId)
  if (sec > 0) send(`/v1/qos?${new URLSearchParams({ id: accId, ev: 'play', sec: String(sec) })}`, beacon)
}

setInterval(() => flush(), 5 * 60_000)
addEventListener('pagehide', () => flush(true))
