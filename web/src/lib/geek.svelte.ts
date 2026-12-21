// Geek režimas:
// kas sekundę /v1/geek/<stotis> (server relay/geek.go) + naršyklės buferis. Rodo components/Geek.svelte.
import { audioStats, player } from './player.svelte'
import { rzFetch, session } from './session'

export type GeekEvent = {
  at: number; ms: number; kind: 'flow' | 'end' | 'freeze' | 'grab' | 'fail'
  got: number; new: number; overlap: number; gap?: boolean; live?: boolean; err?: string; wait?: number; pos: number
}
export type GeekData = {
  hub?: false; now: number; mode: 'normal' | 'hop'; hopEveryMs: number; connPerMin: number
  events: GeekEvent[]; youLagSec?: number; you?: number; head: number; kbps: number; bufferedSec: number; listeners: number; state: string
}

const load = () => { try { return localStorage.getItem('rz.geek') === '1' } catch { return false } }

export const geek = $state({
  on: load(),
  data: null as GeekData | null,
  noHub: false,
  ahead: 0,
  relay: false,
  skew: 0, // serverio laikas − naršyklės laikas
  at: 0, // kada gauti duomenys (naršyklės laikas) – „čia girdi“ juda tarp užklausų
  kbps: [] as number[],
})

export function toggleGeek() {
  geek.on = !geek.on
  try { localStorage.setItem('rz.geek', geek.on ? '1' : '0') } catch { /* nesvarbu */ }
}

let timer = 0
async function poll() {
  const st = player.station
  const s = audioStats()
  geek.ahead = s.ahead
  geek.relay = s.relay
  if (!st || !(await session)) return
  try {
    const t0 = Date.now()
    const r = await rzFetch(`/v1/geek/${encodeURIComponent(st.uuid)}`, { credentials: 'same-origin', cache: 'no-store' })
    if (!r.ok) return
    const d = (await r.json()) as GeekData
    const t1 = Date.now()
    if (player.station?.uuid !== st.uuid) return
    if (d.hub === false) { geek.noHub = true; geek.data = null; return }
    geek.noHub = false
    // laikrodžių skirtumas – vidurys tarp užklausos ir atsakymo, išlygintas: kitaip kas sekundę tinklo
    // delsa perstumtų visą juostą (šokinėtų)
    const sk = d.now - (t0 + t1) / 2
    geek.skew = !geek.data || Math.abs(sk - geek.skew) > 2000 ? sk : geek.skew + (sk - geek.skew) * 0.1
    geek.data = d
    geek.at = t1
    geek.kbps = [...geek.kbps, d.kbps].slice(-60)
  } catch { /* tinklas – kitą kartą */ }
}

$effect.root(() => {
  $effect(() => {
    if (!geek.on) return
    void player.station?.uuid
    geek.data = null
    geek.kbps = []
    poll()
    timer = setInterval(poll, 1000)
    return () => clearInterval(timer)
  })
})
