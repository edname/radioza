// Šviesi / tamsi tema.
// „auto“ seka sistemą (gyvai, kai ji persijungia); data-theme visada rodo, kokia tema matoma dabar.
// Pasirinkimas – localStorage „rz.theme“; public/theme.js jį pritaiko
// prieš pirmą piešimą (be mirgėjimo – CSP neleidžia įterptų skriptų).
export type ThemeMode = 'auto' | 'light' | 'dark'
const KEY = 'rz.theme'
const ORDER: ThemeMode[] = ['auto', 'light', 'dark']

function load(): ThemeMode {
  try {
    const s = localStorage.getItem(KEY)
    if (s === 'light' || s === 'dark') return s
  } catch { /* nėra */ }
  return 'auto'
}

export const theme = $state({ mode: load() as ThemeMode })

const mq = matchMedia('(prefers-color-scheme: light)')

/** Ar dabar rodoma šviesi tema (įskaitant „auto“ pagal sistemą). */
export const isLight = () => theme.mode === 'light' || (theme.mode === 'auto' && mq.matches)

function apply() {
  document.documentElement.dataset.theme = isLight() ? 'light' : 'dark'
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', isLight() ? '#ffffff' : '#000000')
}

export function setTheme(mode: ThemeMode) {
  theme.mode = mode
  try {
    if (mode === 'auto') localStorage.removeItem(KEY)
    else localStorage.setItem(KEY, mode)
  } catch { /* pilna */ }
  apply()
}

/** auto → šviesi → tamsi → auto */
export const nextTheme = () => setTheme(ORDER[(ORDER.indexOf(theme.mode) + 1) % ORDER.length])

mq.addEventListener('change', apply)
apply()
