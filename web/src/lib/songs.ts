// Stoties neseniai grotos dainos (serveris GET /v1/songs/<uuid>, songs paketas). Istorija yra tik tų stočių, kurias kas nors klausė per RadioZA serverį.
import { i18n, t } from './i18n.svelte'
import { rzFetch } from './session'

/** Datų ir laikų formatui – pagal pasirinktą kalbą. */
export const locale = () => (i18n.lang === 'en' ? 'en-GB' : 'lt-LT')

export interface Song { t: number; title: string }

export async function fetchSongs(uuid: string): Promise<Song[]> {
  try {
    const r = await rzFetch(`/v1/songs/${encodeURIComponent(uuid)}`, { credentials: 'same-origin' })
    if (!r.ok) return []
    const j = await r.json()
    return Array.isArray(j.songs) ? j.songs.filter((s: Song) => s && typeof s.title === 'string' && s.title) : []
  } catch { return [] }
}

/** „prieš 3 min.“, „prieš 2 val.“, senesni – data. */
export function ago(at: number, now = Date.now()): string {
  const m = Math.floor((now - at) / 60_000)
  if (m < 1) return t('ką tik', 'just now')
  if (m < 60) return t(`prieš ${m} min.`, `${m} min ago`)
  const h = Math.floor(m / 60)
  if (h < 24) return t(`prieš ${h} val.`, `${h} h ago`)
  return new Date(at).toLocaleDateString(locale(), { month: 'short', day: 'numeric' })
}

export const clock = (at: number) => new Date(at).toLocaleTimeString(locale(), { hour: '2-digit', minute: '2-digit' })

/** Kiek laiko paskutinė žinoma daina rodoma, kol stotis neatsiuntė dabartinės (dainos dažniausiai trumpesnės). */
export const LAST_MS = 30 * 60_000
