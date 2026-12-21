import { i18n } from './i18n.svelte'

// Žanrai naršymui (Radio Browser žymos) su lietuviškais pavadinimais ir spalvomis.
export const GENRES: { tag: string; name: string; en: string; color: string }[] = [
  { tag: 'pop', name: 'Pop', en: 'Pop', color: '#e13300' },
  { tag: 'rock', name: 'Rokas', en: 'Rock', color: '#8d67ab' },
  { tag: 'dance', name: 'Šokių', en: 'Dance', color: '#1e3264' },
  { tag: 'electronic', name: 'Elektroninė', en: 'Electronic', color: '#0d73ec' },
  { tag: 'news', name: 'Žinios', en: 'News', color: '#477d95' },
  { tag: 'jazz', name: 'Džiazas', en: 'Jazz', color: '#bc5900' },
  { tag: 'classical', name: 'Klasika', en: 'Classical', color: '#7d4b32' },
  { tag: 'hits', name: 'Hitai', en: 'Hits', color: '#e8115b' },
  { tag: '80s', name: '80-ieji', en: '80s', color: '#e91429' },
  { tag: '90s', name: '90-ieji', en: '90s', color: '#006450' },
  { tag: 'oldies', name: 'Senos dainos', en: 'Oldies', color: '#a56752' },
  { tag: 'chillout', name: 'Atsipalaiduoti', en: 'Chillout', color: '#27856a' },
  { tag: 'talk', name: 'Pokalbiai', en: 'Talk', color: '#503750' },
  { tag: 'hiphop', name: 'Hip-hop', en: 'Hip-hop', color: '#ba5d07' },
  { tag: 'house', name: 'House', en: 'House', color: '#148a08' },
  { tag: 'metal', name: 'Metalas', en: 'Metal', color: '#777777' },
  { tag: 'country', name: 'Kantri', en: 'Country', color: '#d84000' },
  { tag: 'ambient', name: 'Ambient', en: 'Ambient', color: '#1e3264' },
  { tag: 'lounge', name: 'Lounge', en: 'Lounge', color: '#af2896' },
  { tag: 'blues', name: 'Bliuzas', en: 'Blues', color: '#2d46b9' },
  { tag: 'reggae', name: 'Regis', en: 'Reggae', color: '#509bf5' },
  { tag: 'latin', name: 'Lotynų', en: 'Latin', color: '#e1118c' },
  { tag: 'soul', name: 'Soul', en: 'Soul', color: '#8c1932' },
  { tag: 'sport', name: 'Sportas', en: 'Sport', color: '#608108' },
]

export const genreName = (tag: string) => {
  const g = GENRES.find((g) => g.tag === tag)
  return g ? (i18n.lang === 'en' ? g.en : g.name) : tag.charAt(0).toUpperCase() + tag.slice(1)
}
export const genreColor = (tag: string) => GENRES.find((g) => g.tag === tag)?.color
