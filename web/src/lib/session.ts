import { i18n } from './i18n.svelte'

/** Užklausa į mūsų API (/v1/...): su kalba (X-Radioza-Lang) – serveris pagal ją rašo klaidas ir laiškus.
 * Ne srautams (/v1/stream), ne EventSource ir ne kitiems domenams. */
export function rzFetch(url: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers)
  headers.set('X-Radioza-Lang', i18n.lang)
  return fetch(url, { ...init, headers })
}

// Serverio web sesija (slapukas „rz“) – be jos /v1 kvietimai neleidžiami.
export const session: Promise<boolean> = rzFetch('/v1/session', { method: 'POST', credentials: 'same-origin' })
  .then((r) => r.ok)
  .catch(() => false)
