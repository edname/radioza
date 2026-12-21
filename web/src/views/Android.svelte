<script lang="ts">
  import Icon from '../components/Icon.svelte'
  import { t } from '../lib/i18n.svelte'
  import { OBTAINIUM_ADD_URL, OBTAINIUM_URL, RELEASES_URL } from '../lib/support'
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

  <a class="dl" href={RELEASES_URL} target="_blank" rel="noopener">
    <Icon name="download" size={22} stroke={2.4} />{t('Atsisiųsti iš GitHub', 'Download from GitHub')}
  </a>
  <div class="meta">{t('Android 10 ar naujesnis. Versija, kas naujo ir SHA-256 – GitHub puslapyje.', 'Android 10 or later. Version, release notes and SHA-256 are on GitHub.')}</div>

  <h2>{t('Su Obtainium – lengvi atnaujinimai', 'With Obtainium – easy updates')}</h2>
  <p class="lead">{t('Rekomenduojame: Obtainium įdiegia RadioZA tiesiai iš GitHub ir praneša apie naujas versijas.', 'Recommended: Obtainium installs RadioZA straight from GitHub and tells you about new versions.')}</p>
  <ol>
    <li>{t('Telefone įsidiek', 'On your phone, install')} <a href={OBTAINIUM_URL} target="_blank" rel="noopener">Obtainium</a>.</li>
    <li><a href={OBTAINIUM_ADD_URL} target="_blank" rel="noopener">{t('Pridėk RadioZA į Obtainium', 'Add RadioZA to Obtainium')}</a>.</li>
    <li>{t('Sąraše atidaryk RadioZA ir paspausk „Install“.', 'Open RadioZA in the list and tap “Install”.')}</li>
  </ol>

  <h2>{t('Arba tik APK failas', 'Or just the APK file')}</h2>
  <ol>
    <li>{t('Atsisiųsk .apk failą iš GitHub.', 'Download the .apk file from GitHub.')}</li>
    <li>{t('Atidaryk jį. Jei telefonas paklaus – leisk naršyklei diegti programas („Nežinomos programos“).', 'Open it. If your phone asks, allow the browser to install apps (“Install unknown apps”).')}</li>
  </ol>
  <div class="note">{t('Jei RadioZA jau turi, jos netrink: nauja versija diegiama ant viršaus, mėgstamos ir grojaraščiai išlieka.', 'If you already have RadioZA, do not remove it: new versions install over the old one, keeping your liked stations and playlists.')}</div>
  <div class="note"><b>Android Auto:</b> {t('ne iš „Play“ įdiegtos programos automobilio ekrane rodomos tik įjungus Android Auto nustatymuose kūrėjo režimą (10 kartų paspausti „Versija“) ir jame „Unknown sources“.',
    'apps not installed from Google Play only show on the car screen after you enable developer mode in Android Auto settings (tap “Version” 10 times) and turn on “Unknown sources” there.')}</div>

  <ul class="feat">
    <li><b>{t('Greitas startas', 'Fast start')}</b><span>{t('Stotys groja per mūsų serverį, kuris laiko jų buferį – garsas pasigirsta per mažiau nei sekundę.', 'Stations play through our server, which keeps them buffered – sound starts in under a second.')}</span></li>
    <li><b>{t('Be pertraukų važiuojant', 'No dropouts on the road')}</b><span>{t('Telefone yra garso atsarga; trumpam dingus ryšiui radijas groja toliau ir tęsia ten, kur buvo.', 'Your phone keeps an audio reserve; if the connection drops briefly, the radio keeps playing and picks up where it left off.')}</span></li>
    <li><b>{t('Kas groja', 'Now playing')}</b><span>{t('Dainos pavadinimas grotuve, pranešime ir Android Auto ekrane.', 'Song title in the player, the notification and on the Android Auto screen.')}</span></li>
    <li><b>{t('Automatinė kokybė', 'Automatic quality')}</b><span>{t('Visada geriausias srautas; jei stringa – pati perjungia į lengvesnį.', 'Always the best stream; if it stutters, it switches to a lighter one by itself.')}</span></li>
  </ul>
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
  .lead { color: var(--dim); margin: 0 0 10px; }
  ol a { color: var(--accent-text); font-weight: 700; }
  ol a:hover { text-decoration: underline; }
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
