// Spalvos be paveikslėlio analizės (stočių logotipai be CORS): atspalvis iš pavadinimo.
export function hue(s: string): number {
  let h = 0
  for (const c of s) h = (h * 31 + c.charCodeAt(0)) >>> 0
  return h % 360
}

export const tint = (s: string, l = 32) => `hsl(${hue(s)} 45% ${l}%)`

export function initials(name: string): string {
  const w = name.replace(/[^\p{L}\p{N}\s]/gu, ' ').split(/\s+/).filter(Boolean)
  if (!w.length) return '♪'
  return (w.length === 1 ? w[0].slice(0, 2) : w[0][0] + w[1][0]).toUpperCase()
}

/** Logotipas per https (http puslapyje būtų blokuojamas); nepavykus – raidžių viršelis. */
export const logo = (u: string) => (u ? u.replace(/^http:\/\//, 'https://') : '')
