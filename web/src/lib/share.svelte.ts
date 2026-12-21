import type { Station } from './api'
import { stationLink } from './link'
import { t } from './i18n.svelte'

// Stoties nuoroda dalintis: https://radioza.lt/<šalis>/<pavadinimas> (lib/link.ts) – serveris jai duoda pavadinimą ir logotipą peržiūrai
// (Messenger, WhatsApp…), atidarius – stoties puslapis su ▶.

export const toast = $state({ text: '', n: 0, action: null as null | { label: string; run: () => void } })

/** Trumpas pranešimas apačioje; su `action` – ir mygtukas (pvz. „Atšaukti“). */
export function say(text: string, ms = 2600, action: { label: string; run: () => void } | null = null) {
  toast.text = text
  toast.action = action
  const n = ++toast.n
  setTimeout(() => { if (toast.n === n) toast.text = '' }, ms)
}

export const stationUrl = async (s: Station) => location.origin + (await stationLink(s))

/** Telefone – sistemos „Bendrinti“ langas, kompiuteryje – nukopijuojama. */
export async function share(s: Station) {
  await shareLink(await stationUrl(s), `${s.name} – RadioZA`, t(`Klausyk „${s.name}“ per RadioZA`, `Listen to “${s.name}” on RadioZA`))
}

/** Bet kokia nuoroda (pvz. viešas grojaraštis): telefone – „Bendrinti“, kompiuteryje – nukopijuojama. */
export async function shareLink(url: string, title: string, text: string) {
  if (navigator.share && matchMedia('(pointer: coarse)').matches) {
    try { await navigator.share({ title, text, url }); return }
    catch (e) { if ((e as DOMException).name === 'AbortError') return }
  }
  if (await copy(url)) say(t('Nuoroda nukopijuota', 'Link copied'))
  else say(url, 8000) // nepavyko nukopijuoti – bent parodyti
}

export async function copy(text: string): Promise<boolean> {
  try { await navigator.clipboard.writeText(text); return true } catch { /* senesnis būdas žemiau */ }
  try {
    const t = document.createElement('textarea')
    t.value = text
    t.setAttribute('readonly', '')
    t.style.cssText = 'position:fixed;opacity:0;top:0;left:0'
    document.body.appendChild(t)
    t.select()
    const ok = document.execCommand('copy')
    t.remove()
    return ok
  } catch { return false }
}
