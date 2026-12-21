// Parama autoriui – Buy Me a Coffee.
// Programos kodas (AGPL-3.0): paleidus pakeistą RadioZA kitiems, nuoroda turi vesti į pakeistą kodą.
export const SOURCE_URL = 'https://github.com/edname/radioza'
// Android programa platinama tik per GitHub; Obtainium (https://obtainium.imranr.dev) iš ten pat ją ir atnaujina.
export const RELEASES_URL = SOURCE_URL + '/releases/latest'
export const OBTAINIUM_URL = 'https://github.com/ImranR98/Obtainium/releases/latest'
export const OBTAINIUM_ADD_URL = 'https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/' + SOURCE_URL
// radioza.lt pašto adresai rodomi tik ten – savame serveryje jie klaidintų.
export const official = typeof location !== 'undefined' && location.hostname === 'radioza.lt'
export const SUPPORT_URL = 'https://buymeacoffee.com/edname'
