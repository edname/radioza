import { i18n } from './i18n.svelte'

/** Lietuviškas linksnis: 1 [one], 2–9 [few], 0 ir 10–20 [many]. */
export function plural(k: number, one: string, few: string, many: string): string {
  const w = k % 10 === 1 && k % 100 !== 11 ? one : k % 10 >= 2 && (k % 100 < 10 || k % 100 >= 20) ? few : many
  return `${k} ${w}`
}

/** Lietuviškai – trys linksniai, angliškai – vienaskaita / daugiskaita. */
export function plural2(k: number, one: string, few: string, many: string, en1: string, enN: string): string {
  return i18n.lang === 'en' ? `${k} ${k === 1 ? en1 : enN}` : plural(k, one, few, many)
}

export const stations = (k: number) => plural2(k, 'stotis', 'stotys', 'stočių', 'station', 'stations')
export const listeners = (k: number) => plural2(k, 'klausytojas', 'klausytojai', 'klausytojų', 'listener', 'listeners')
export const followers = (k: number) => plural2(k, 'sekėjas', 'sekėjai', 'sekėjų', 'follower', 'followers')

/** Klaidos tekstas rodymui – iš didžiosios raidės. */
export function errorText(e: unknown): string {
  const m = (e as Error).message
  return m.charAt(0).toUpperCase() + m.slice(1)
}
