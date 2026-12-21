// „Kas groja“ iš serverio (SSE /v1/events) – tą pačią informaciją gauna ir Android programa.
export interface Now { id: string; state: string; title?: string; kbps: number; listeners: number }

let es: EventSource | null = null
let current = ''
let last: Now | null = null

export function follow(uuid: string, on: (n: Now) => void) {
  // Resumed after a pause: the title may have changed meanwhile, and the server sends it only once.
  if (uuid === current && es) { if (last) on(last); return }
  stop()
  current = uuid
  if (!uuid) return
  es = new EventSource(`/v1/events?ids=${encodeURIComponent(uuid)}`)
  es.addEventListener('now', (e) => {
    try {
      const n = JSON.parse((e as MessageEvent).data) as Now
      if (n.id === current) on((last = n))
    } catch { /* blogas įvykis */ }
  })
}

export function stop() {
  es?.close()
  es = null
  current = ''
  last = null
}
