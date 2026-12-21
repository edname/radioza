import { rzFetch, session } from './session'

// Neveikiančios stotys (serveris, docs/api.md `/v1/dead`): web ir Android praneša, ar stotis pradėjo groti, ar visi jos
// srautai nepavyko; kelis kartus per ilgesnį laiką niekam negrojusi stotis sąrašuose nerodoma.

export const dead = new Set<string>()
/** Stotys, kurių HLS formato serveris nemoka (MPEG-TS ir pan., `/v1/dead` „hls“) – naršyklė be savo HLS jų negroja. */
export const noHls = new Set<string>()

/** Ta pati radija skirtingais pavadinimais (serveris, `/v1/same`): uuid pradžia (13 ženklų) → [grupė, vieta joje]; 0 – geriausias vardas. */
const same = new Map<string, [number, number]>()
const short = (id: string) => id.slice(0, 13).toLowerCase()

async function loadSame() {
  try {
    if (!(await session)) return
    const r = await rzFetch('/v1/same', { credentials: 'same-origin' })
    if (!r.ok) return
    const { groups } = (await r.json()) as { groups: string[][] }
    same.clear()
    groups.forEach((g, n) => g.forEach((id, i) => same.set(id, [n, i])))
  } catch { /* be sąrašo – rodoma viskas */ }
}

/**
 * Iš tos pačios radijos įrašų lieka vienas – geriausiu vardu iš esančių sąraše, populiariausio vietoje. Tik katalogo sąrašams; biblioteka neliečiama.
 */
export function collapse<T extends { uuid: string }>(list: T[]): T[] {
  const at = new Map<number, number>()
  const out: T[] = []
  for (const s of list) {
    const g = same.get(short(s.uuid))
    const i = g && at.get(g[0])
    if (!g || i === undefined) {
      if (g) at.set(g[0], out.length)
      out.push(s)
    } else if (g[1] < same.get(short(out[i].uuid))![1]) out[i] = s
  }
  return out
}

async function load() {
  try {
    if (!(await session)) return
    const r = await rzFetch('/v1/dead', { credentials: 'same-origin' })
    if (!r.ok) return
    const { ids, hls } = (await r.json()) as { ids: string[]; hls?: string[] }
    dead.clear()
    for (const id of ids) dead.add(id)
    noHls.clear()
    for (const id of hls || []) noHls.add(id)
  } catch { /* be sąrašo – rodoma viskas */ }
}

/** Sąrašai laukia neveikiančių stočių ir dublių sąrašų, bet ne ilgiau kaip 1,5 s. */
export const deadReady: Promise<void> = Promise.race([Promise.all([load(), loadSame()]).then(() => {}), new Promise<void>((r) => setTimeout(r, 1500))])
setInterval(load, 30 * 60_000)
setInterval(loadSame, 6 * 3600_000)

const sent = new Set<string>()

/** Galutinis bandymo rezultatas; ta pati stotis ir rezultatas – vieną kartą per 10 min. */
export function report(id: string, ok: boolean) {
  const k = id + ok
  if (sent.has(k)) return
  sent.add(k)
  setTimeout(() => sent.delete(k), 10 * 60_000)
  if (ok) dead.delete(id)
  session.then((s) => {
    if (s) rzFetch(`/v1/health?id=${encodeURIComponent(id)}&ok=${ok ? 1 : 0}`, { method: 'POST', credentials: 'same-origin' }).catch(() => {})
  })
}
