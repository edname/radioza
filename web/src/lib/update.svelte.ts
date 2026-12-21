// Nauja web versija: įkėlus naują versiją
// (deploy-web.sh) pasikeičia index.html nurodomas `assets/index-<hash>.js`. Tikrinama kas 10 min. ir grįžus į kortelę
// (ne dažniau kaip kas minutę); pasikeitus – components/UpdatePill.svelte siūlo perkrauti. Grotuvas po perkrovimo
// tęsia tą pačią stotį (player.svelte.ts restore).
export const update = $state({ ready: false, hidden: false })

const re = /assets\/index-[\w-]+\.js/
const mine = document.querySelector<HTMLScriptElement>('script[type="module"][src*="/assets/index-"]')?.src.match(re)?.[0]
let last = 0

async function check() {
  if (!mine || update.ready || Date.now() - last < 60_000) return
  last = Date.now()
  try {
    const r = await fetch('/', { cache: 'no-store' })
    if (!r.ok) return
    const now = (await r.text()).match(re)?.[0]
    if (now && now !== mine) update.ready = true
  } catch { /* tinklas – kitą kartą */ }
}

if (mine) {
  setInterval(check, 10 * 60_000)
  document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') check() })
  addEventListener('focus', check)
}

export const reload = () => location.reload()
