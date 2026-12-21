<script lang="ts">
  import Icon from '../components/Icon.svelte'
  import { i18n, t } from '../lib/i18n.svelte'
  import { official } from '../lib/support'

  type Rel = { versionName: string; url: string; size?: number; sha256?: string; date?: string; notes?: string }
  let rel = $state<Rel | null>(null)
  // Programą platina tik radioza.lt – kiti serveriai /android/ nukreipia ten, o CSP kito adreso skaityti neleidžia.
  if (official) {
    fetch('/android/latest.json', { cache: 'no-store' })
      .then((r) => (r.ok ? r.json() : Promise.reject(r.status)))
      .then((v: Rel) => (rel = v))
      .catch(() => {})
  }
  const mb = (n?: number) => (n ? (i18n.lang === 'en' ? (n / 1048576).toFixed(1) : (n / 1048576).toFixed(1).replace('.', ',')) + ' MB' : '')
</script>

<div class="and">
  <div class="hero">
    <span class="mark"><Icon name="globe" size={40} /></span>
    <div>
      <small>{t('Android programa', 'Android app')}</small>
      <h1>Radio<span>ZA</span></h1>
      <p>{t('Tos pačios stotys telefone ir automobilyje – Android Auto.', 'The same stations on your phone and in your car – Android Auto.')}</p>
    </div>
  </div>

  <a class="dl" href={rel?.url || '/android/'}>
    <Icon name="download" size={22} stroke={2.4} />{rel ? t(`Atsisiųsti Android ${rel.versionName}`, `Download Android ${rel.versionName}`) : t('Atsisiųsti Android programą', 'Download the Android app')}
  </a>
  <div class="meta">
    {[mb(rel?.size), t('Android 10 ar naujesnis', 'Android 10 or later'), rel?.date].filter(Boolean).join(' · ')}
    {#if rel?.sha256}<br /><code>SHA-256 {rel.sha256}</code>{/if}
  </div>
  {#if rel?.notes}<p class="notes">{t('Kas naujo', 'What’s new')}: {rel.notes}</p>{/if}

  <ul class="feat">
    <li><b>{t('Greitas startas', 'Fast start')}</b><span>{t('Stotys groja per mūsų serverį, kuris laiko jų buferį – garsas pasigirsta per mažiau nei sekundę.', 'Stations play through our server, which keeps them buffered – sound starts in under a second.')}</span></li>
    <li><b>{t('Be pertraukų važiuojant', 'No dropouts on the road')}</b><span>{t('Telefone yra garso atsarga; trumpam dingus ryšiui radijas groja toliau ir tęsia ten, kur buvo.', 'Your phone keeps an audio reserve; if the connection drops briefly, the radio keeps playing and picks up where it left off.')}</span></li>
    <li><b>{t('Kas groja', 'Now playing')}</b><span>{t('Dainos pavadinimas grotuve, pranešime ir Android Auto ekrane.', 'Song title in the player, the notification and on the Android Auto screen.')}</span></li>
    <li><b>{t('Automatinė kokybė', 'Automatic quality')}</b><span>{t('Visada geriausias srautas; jei stringa – pati perjungia į lengvesnį.', 'Always the best stream; if it stutters, it switches to a lighter one by itself.')}</span></li>
  </ul>

  <h2>{t('Kaip įdiegti', 'How to install')}</h2>
  <ol>
    <li>{t('Telefone paspausk mygtuką „Atsisiųsti“.', 'On your phone, tap “Download”.')}</li>
    <li>{t('Atidaryk atsisiųstą failą. Jei telefonas paklaus – leisk naršyklei diegti programas („Nežinomos programos“).', 'Open the downloaded file. If your phone asks, allow the browser to install apps (“Install unknown apps”).')}</li>
    <li>{t('Paspausk „Įdiegti“. Nauja versija diegiama taip pat – ant viršaus, mėgstamos ir grojaraščiai išlieka.', 'Tap “Install”. New versions install the same way – over the old one, keeping your liked stations and playlists.')}</li>
  </ol>
  <div class="note">{t('Programa pati patikrina, ar svetainėje yra naujesnė versija, ir pradžios ekrane parodo mygtuką „Atnaujinti“.', 'The app checks the website for a newer version by itself and shows an “Update” button on the home screen.')}</div>
  <div class="note"><b>Android Auto:</b> {t('ne iš „Play“ įdiegtos programos automobilio ekrane rodomos tik įjungus Android Auto nustatymuose kūrėjo režimą (10 kartų paspausti „Versija“) ir jame „Unknown sources“.',
    'apps not installed from Google Play only show on the car screen after you enable developer mode in Android Auto settings (tap “Version” 10 times) and turn on “Unknown sources” there.')}</div>
</div>

<style>
  .and { max-width: 720px; padding: 16px 12px 32px; }
  .hero { display: flex; align-items: center; gap: 20px; margin-bottom: 24px; }
  .mark { width: 96px; height: 96px; border-radius: 22px; background: #1f4fd1; display: grid; place-items: center; color: #fff; flex: none; }
  small { font-size: 14px; font-weight: 700; color: var(--dim); }
  h1 { font-size: 48px; margin: 0; letter-spacing: -.04em; line-height: 1.05; }
  h1 span { color: var(--accent-text); }
  .hero p { margin: 6px 0 0; color: var(--dim); }
  .dl { display: inline-flex; align-items: center; gap: 10px; background: var(--accent); color: #000; font-weight: 700; font-size: 17px; padding: 14px 26px; border-radius: 999px; }
  .dl:hover { filter: brightness(1.08); transform: scale(1.02); }
  .meta { color: var(--dim); font-size: 14px; margin-top: 12px; }
  code { font-size: 11px; word-break: break-all; }
  .notes { color: var(--dim); font-size: 14px; }
  .feat { list-style: none; padding: 0; margin: 32px 0 0; display: grid; gap: 10px; }
  .feat li { background: var(--card); border-radius: 8px; padding: 14px 16px; }
  .feat b { display: block; }
  .feat span { color: var(--dim); font-size: 15px; }
  h2 { font-size: 22px; margin: 36px 0 10px; }
  ol { padding-left: 22px; margin: 0; line-height: 1.6; }
  .note { background: var(--card); border-left: 3px solid var(--accent); border-radius: 6px; padding: 12px 14px; color: var(--dim); font-size: 15px; margin-top: 14px; }
  .note b { color: var(--text); }
  @media (max-width: 760px) { .and { padding: 8px 0 24px; } .mark { width: 72px; height: 72px; } h1 { font-size: 36px; } }
</style>
