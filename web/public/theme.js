// Tema prieš pirmą piešimą (be tamsaus/šviesaus mirgėjimo). Atskiras failas, nes CSP (script-src 'self')
// neleidžia įterptų skriptų. Toliau temą valdo src/lib/theme.svelte.ts (raktas „rz.theme“: light | dark; nėra – auto).
(function () {
  var m = null
  try { m = localStorage.getItem('rz.theme') } catch (e) { /* nėra */ }
  var root = document.documentElement
  root.classList.add('js') // serverio aprašas (#ssr) rodomas tik be JavaScript arba programėlės apačioje (lib/ssr.svelte.ts)
  var light = m === 'light' || (m !== 'dark' && window.matchMedia && matchMedia('(prefers-color-scheme: light)').matches)
  root.setAttribute('data-theme', light ? 'light' : 'dark')
  var meta = document.querySelector('meta[name="theme-color"]')
  if (meta) meta.setAttribute('content', light ? '#ffffff' : '#000000')
})()
