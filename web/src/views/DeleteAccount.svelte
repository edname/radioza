<script lang="ts">
  // Paskyros ištrynimas (#/istrinti-paskyra) – Google Play reikalauja, kad paskyrą būtų galima ištrinti ir programoje,
  // ir svetainėje. Serveris: POST /v1/account/delete (docs/accounts.md).
  import { account, deleteAccount } from '../lib/library.svelte'
  import FormCard from '../components/FormCard.svelte'
  import { t } from '../lib/i18n.svelte'
  import { errorText } from '../lib/text'
  import { official } from '../lib/support'

  let password = $state('')
  let sure = $state(false)
  let busy = $state(false)
  let err = $state('')
  let done = $state(false)
  let email = $state('')

  async function submit(e: SubmitEvent) {
    e.preventDefault()
    err = ''
    busy = true
    try {
      email = account.email
      await deleteAccount(password)
      done = true
    } catch (x) {
      err = errorText(x)
    } finally {
      busy = false
    }
  }
</script>

<FormCard>
  {#if done}
    <h1>{t('Paskyra ištrinta', 'Account deleted')}</h1>
    <p class="sub">{t(`${email} paskyra ir visi jos duomenys pašalinti. Ačiū, kad klausei!`, `The ${email} account and all its data have been removed. Thanks for listening!`)}</p>
    <a class="btn" href="#/">{t('Į pradžią', 'Go to Home')}</a>
  {:else}
    <h1>{t('Ištrinti paskyrą', 'Delete account')}</h1>
    <p class="sub">{t('Visam laikui bus pašalinti: el. paštas, slaptažodis, rodomas vardas, mėgstamos, grojaraščiai (ir vieši), sekimai, neseniai klausytos ir visi prisijungimai kituose įrenginiuose. Atkurti nebus galima.',
      'This permanently removes your email, password, display name, liked stations, playlists (including public ones), follows, listening history and all sign-ins on other devices. It can’t be undone.')}</p>
    {#if !account.checked}
      <p class="sub">{t('Tikrinama…', 'Checking…')}</p>
    {:else if !account.email}
      <p class="sub">{t('Pirmiausia prisijunk prie paskyros, kurią nori ištrinti, ir grįžk į šį puslapį.', 'First log in to the account you want to delete and come back to this page.')}
        {#if official}{t('Negali prisijungti – parašyk į', 'Can’t log in? Email')} <a href="mailto:info@radioza.lt">info@radioza.lt</a> {t('iš paskyros el. pašto.', 'from the account’s email address.')}{/if}</p>
      <a class="btn" href="#/login">{t('Prisijungti', 'Log in')}</a>
    {:else}
      <form onsubmit={submit}>
        <p class="who">{t('Paskyra', 'Account')}: <b>{account.email}</b></p>
        <label>{t('Slaptažodis patvirtinimui', 'Password to confirm')}
          <input type="password" bind:value={password} required autocomplete="current-password" />
        </label>
        <label class="chk"><input type="checkbox" bind:checked={sure} /> {t('Suprantu, kad atkurti nebus galima', 'I understand this can’t be undone')}</label>
        {#if err}<p class="err">{err}</p>{/if}
        <button class="btn danger" disabled={busy || !sure || !password}>{busy ? t('Palauk…', 'Please wait…') : t('Ištrinti visam laikui', 'Delete permanently')}</button>
      </form>
      <p class="switch"><a href="#/library">{t('Atšaukti', 'Cancel')}</a></p>
    {/if}
    <p class="pp"><a href="/privatumas/#istrynimas">{t('Privatumo politika', 'Privacy policy')}</a></p>
  {/if}
</FormCard>

<style>
  .sub a, .pp a { color: var(--text); text-decoration: underline; }
  .who { margin: 0; font-size: 14px; color: var(--dim); word-break: break-all; }
  .who b { color: var(--text); }
  label.chk { flex-direction: row; align-items: center; gap: 10px; font-weight: 400; color: var(--dim); }
  label.chk input { width: 18px; height: 18px; accent-color: #e5534b; }
  .btn.danger { background: #e5534b; color: #fff; }
  .pp { font-size: 13px; margin: 18px 0 0; }
</style>
