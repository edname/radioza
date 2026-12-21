import { i18n } from './i18n.svelte'

const dn = (l: string) => { try { return new Intl.DisplayNames([l], { type: 'region' }) } catch { return null } }
const names = { lt: dn('lt'), en: dn('en') }

/** Šalies pavadinimas pasirinkta kalba (Intl.DisplayNames). */
export function countryName(code: string): string {
  if (!code) return ''
  try { return names[i18n.lang]?.of(code.toUpperCase()) || code } catch { return code }
}

export function flag(code: string): string {
  if (!/^[A-Za-z]{2}$/.test(code)) return '🌐'
  return String.fromCodePoint(...[...code.toUpperCase()].map((c) => 0x1f1a5 + c.charCodeAt(0)))
}

/** Naršyklės regionas (pvz. „lt-LT“ → LT); numatytoji – Lietuva. */
export function homeCountry(): string {
  // Laiko juosta patikimesnė už kalbą (daug kas Lietuvoje naudoja „en-US“ naršyklę).
  try { if (Intl.DateTimeFormat().resolvedOptions().timeZone === "Europe/Vilnius") return "LT" } catch { /* nėra */ }
  for (const l of navigator.languages || [navigator.language]) {
    const m = /-([A-Z]{2})$/i.exec(l)
    if (m) return m[1].toUpperCase()
  }
  return 'LT'
}
