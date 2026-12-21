import { router } from './router.svelte'

// Atnaujinus puslapį (F5) ar atidarius nuorodą su sąrašu (pvz. /s/…/<uuid>#/tag/ambient) – sąrašas vieną kartą
// paslenkamas iki grojančios stoties. Tik iki pirmo vartotojo
// veiksmo ar perėjimo kitur; stoties puslapio „Daugiau – <šalis>“ sąrašas neslenkamas.
let pending = true
const stop = () => (pending = false)
for (const ev of ['hashchange', 'pointerdown', 'keydown', 'wheel', 'touchstart']) addEventListener(ev, stop, { once: true, passive: true })
setTimeout(stop, 20_000)

export function revealOnce(el: HTMLElement) {
  if (!pending || router.route.name === 'station') return
  pending = false
  requestAnimationFrame(() => el.scrollIntoView({ block: 'center' }))
}
