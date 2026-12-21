// Kalba: lietuvių / anglų.
// Tekstai rašomi poromis vietoje: t('Groti', 'Play') – be raktų žodyno, lietuviškas šalia angliško.
// Reaktyvu: t() skaito $state, todėl šablonuose ir $derived persipiešia pakeitus kalbą.
export type Lang = 'lt' | 'en'
const KEY = 'rz.lang'

function detect(): Lang {
  try {
    const s = localStorage.getItem(KEY)
    if (s === 'lt' || s === 'en') return s
  } catch { /* nėra */ }
  // Serverio puslapis lankytojui, kurio naršyklė kalbos nenurodė (pvz. paieškos robotas), – puslapio kalba.
  const page = document.documentElement.dataset.lang
  if (page === 'lt' || page === 'en') return page
  const langs = navigator.languages?.length ? navigator.languages : [navigator.language || '']
  if (/^lt\b/i.test(langs[0] || '')) return 'lt'
  if (langs.some((l) => /^lt\b/i.test(l))) return 'lt'
  // Lietuvoje daug kas naudoja „en-US“ naršyklę – laiko juosta Vilniaus → lietuviškai (ankstesni vartotojai)
  try { if (Intl.DateTimeFormat().resolvedOptions().timeZone === 'Europe/Vilnius') return 'lt' } catch { /* nėra */ }
  return 'en'
}

export const i18n = $state({ lang: detect() as Lang })

/** Tekstas pagal kalbą: t('Groti', 'Play'). */
export const t = (lt: string, en: string): string => (i18n.lang === 'en' ? en : lt)

export function setLang(l: Lang) {
  i18n.lang = l
  try { localStorage.setItem(KEY, l) } catch { /* pilna */ }
  document.documentElement.lang = l
}

document.documentElement.lang = i18n.lang
