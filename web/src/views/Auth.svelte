<script lang="ts">
  import { account, forgotPassword, lib, resetPassword, signIn } from '../lib/library.svelte'
  import { go } from '../lib/router.svelte'
  import FormCard from '../components/FormCard.svelte'
  import Icon from '../components/Icon.svelte'
  import { untrack } from 'svelte'
  import { t } from '../lib/i18n.svelte'
  import { errorText } from '../lib/text'
  import { official } from '../lib/support'

  type Mode = 'login' | 'register' | 'forgot' | 'reset'
  let { mode, token = '' }: { mode: Mode; token?: string } = $props()
  let email = $state('')
  let password = $state('')
  let show = $state(false)
  let busy = $state(false)
  let err = $state('')
  let done = $state(false)
  const local = lib.favorites.length + lib.playlists.length
  // Žetonas iš laiško nuorodos – iš adreso juostos išimamas (istorija, ekrano dalijimasis).
  // Komponentas kuriamas iš naujo kiekvienam režimui ({#key} App.svelte) – pradinės reikšmės užtenka.
  untrack(() => { if (mode === 'reset' && token) history.replaceState(null, '', '#/reset') })
  const wantPw = $derived(mode !== 'forgot')

  const titles = $derived<Record<Mode, string>>({
    login: t('Prisijunk prie RadioZA', 'Log in to RadioZA'), register: t('Susikurk RadioZA paskyrą', 'Create a RadioZA account'),
    forgot: t('Pamiršai slaptažodį?', 'Forgot your password?'), reset: t('Naujas slaptažodis', 'New password'),
  })
  const subs = $derived<Record<Mode, string>>({
    login: t('Mėgstamos, grojaraščiai ir klausytos stotys – tos pačios naršyklėje ir telefone.', 'Liked stations, playlists and listening history – the same in your browser and on your phone.'),
    register: t('Mėgstamos, grojaraščiai ir klausytos stotys – tos pačios naršyklėje ir telefone.', 'Liked stations, playlists and listening history – the same in your browser and on your phone.'),
    forgot: t('Įvesk paskyros el. paštą – atsiųsime nuorodą naujam slaptažodžiui nustatyti.', 'Enter your account email – we’ll send you a link to set a new password.'),
    reset: t('Sugalvok naują slaptažodį (bent 8 simboliai). Kituose įrenginiuose reikės prisijungti iš naujo.', 'Choose a new password (at least 8 characters). You’ll need to log in again on other devices.'),
  })
  const buttons = $derived<Record<Mode, string>>({
    login: t('Prisijungti', 'Log in'), register: t('Sukurti paskyrą', 'Create account'),
    forgot: t('Siųsti nuorodą', 'Send link'), reset: t('Išsaugoti ir prisijungti', 'Save and log in'),
  })

  async function submit(e: SubmitEvent) {
    e.preventDefault()
    err = ''
    if (wantPw && password.length < 8) { err = t('Slaptažodis turi būti bent 8 simbolių', 'Password must be at least 8 characters'); return }
    busy = true
    try {
      if (mode === 'forgot') await forgotPassword(email)
      else if (mode === 'reset') await resetPassword(token, password)
      else await signIn(mode, email, password)
      done = true
      if (mode !== 'forgot') setTimeout(() => go('#/library'), 1500)
    } catch (x) {
      err = errorText(x)
    } finally {
      busy = false
    }
  }
</script>

<FormCard>
  {#if account.email && !busy && !done && mode !== 'reset'}
    <h1>{t('Tu prisijungęs', 'You’re logged in')}</h1>
    <p class="sub">{account.email}</p>
    <a class="btn" href="#/library">{t('Į biblioteką', 'Go to library')}</a>
  {:else if done && mode === 'forgot'}
    <h1>{t('Patikrink paštą', 'Check your email')}</h1>
    <p class="sub">{t(`Jei ${email} užregistruotas, per kelias minutes gausi laišką${official ? ' nuo noreply@radioza.lt' : ''} su nuoroda (galioja 1 valandą). Nerandi – pažiūrėk „Spam“ aplanke.`, `If ${email} is registered, you’ll get an email${official ? ' from noreply@radioza.lt' : ''} with a link within a few minutes (valid for 1 hour). Can’t find it? Check your spam folder.`)}</p>
    <a class="btn" href="#/login">{t('Į prisijungimą', 'Back to log in')}</a>
  {:else if done}
    <h1>{mode === 'register' ? t('Paskyra sukurta', 'Account created') : mode === 'reset' ? t('Slaptažodis pakeistas', 'Password changed') : t('Prisijungta', 'Logged in')}</h1>
    <p class="sub ok"><Icon name="check" size={18} /> {t('Mėgstamos ir grojaraščiai sujungti su paskyra – prisijunk su ja ir telefono programoje.', 'Your liked stations and playlists are now saved to your account – log in with it in the phone app too.')}</p>
  {:else if mode === 'reset' && !token}
    <h1>{t('Nuoroda nepilna', 'Incomplete link')}</h1>
    <p class="sub">{t('Atidaryk nuorodą iš laiško dar kartą arba paprašyk naujos.', 'Open the link from the email again or request a new one.')}</p>
    <a class="btn" href="#/forgot">{t('Paprašyti naujos nuorodos', 'Request a new link')}</a>
  {:else}
    <h1>{titles[mode]}</h1>
    <p class="sub">{subs[mode]}</p>
    <form onsubmit={submit}>
      {#if mode !== 'reset'}
        <label>{t('El. paštas', 'Email')}
          <input type="email" bind:value={email} autocomplete="email" required inputmode="email" autocapitalize="off" spellcheck="false" />
        </label>
      {/if}
      {#if wantPw}
        <label>{mode === 'reset' ? t('Naujas slaptažodis', 'New password') : t('Slaptažodis', 'Password')}
          <span class="pw">
            <input type={show ? 'text' : 'password'} bind:value={password} minlength="8" required
              autocomplete={mode === 'login' ? 'current-password' : 'new-password'} />
            <button type="button" onclick={() => (show = !show)} aria-label={show ? t('Slėpti slaptažodį', 'Hide password') : t('Rodyti slaptažodį', 'Show password')}><Icon name="eye" size={20} /></button>
          </span>
          {#if mode !== 'login'}<small>{t('Bent 8 simboliai.', 'At least 8 characters.')}</small>{/if}
        </label>
      {/if}
      {#if mode === 'login'}<a class="forgot" href="#/forgot">{t('Pamiršai slaptažodį?', 'Forgot your password?')}</a>{/if}
      {#if err}<p class="err">{err}</p>{/if}
      {#if local && !account.email && mode !== 'forgot'}<p class="note">{t('Šioje naršyklėje esančios mėgstamos ir grojaraščiai bus pridėti prie paskyros.', 'Liked stations and playlists in this browser will be added to your account.')}</p>{/if}
      <button class="btn" disabled={busy}>{busy ? t('Palauk…', 'Please wait…') : buttons[mode]}</button>
    </form>
    <p class="switch">
      {#if mode === 'register'}{t('Jau turi paskyrą?', 'Already have an account?')} <a href="#/login">{t('Prisijunk', 'Log in')}</a>
      {:else if mode === 'login'}{t('Neturi paskyros?', 'Don’t have an account?')} <a href="#/register">{t('Užsiregistruok', 'Sign up')}</a>
      {:else}<a href="#/login">{t('Grįžti į prisijungimą', 'Back to log in')}</a>{/if}
    </p>
  {/if}
</FormCard>

<style>
  .ok { display: flex; gap: 6px; justify-content: center; align-items: flex-start; }
  .pw { position: relative; display: block; }
  .pw :global(input) { padding-right: 46px; }
  .pw button { position: absolute; right: 8px; top: 50%; transform: translateY(-50%); color: var(--dim); padding: 6px; }
  .note { color: var(--dim); margin: 0; font-size: 13px; }
  .forgot { align-self: flex-start; color: var(--text); font-size: 14px; text-decoration: underline; margin-top: -6px; }
</style>
