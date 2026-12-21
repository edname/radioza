<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { account, signOut } from '../lib/library.svelte'
  import Icon from './Icon.svelte'

  let open = $state(false)
</script>

{#if account.email}
  <div class="acc">
    <button class="avatar" onclick={() => (open = !open)} aria-label={t('Paskyra', 'Account')} aria-expanded={open} title={account.email}>
      {account.email[0].toUpperCase()}
    </button>
    {#if open}
      <button class="backdrop" onclick={() => (open = false)} aria-label={t('Uždaryti', 'Close')}></button>
      <div class="menu" role="menu">
        <div class="who"><small>{t('Prisijungęs', 'Logged in as')}</small>{account.email}</div>
        <div class="state">{account.error || (account.syncing ? t('Sinchronizuojama…', 'Syncing…') : t('Biblioteka sinchronizuota', 'Library synced'))}</div>
        <button role="menuitem" onclick={() => { open = false; signOut() }}><Icon name="logout" size={18} />{t('Atsijungti', 'Log out')}</button>
        <a role="menuitem" class="del" href="#/istrinti-paskyra" onclick={() => (open = false)}>{t('Ištrinti paskyrą', 'Delete account')}</a>
      </div>
    {/if}
  </div>
{:else if account.checked}
  <div class="guest">
    <a class="reg" href="#/register">{t('Registruotis', 'Sign up')}</a>
    <a class="login" href="#/login">{t('Prisijungti', 'Log in')}</a>
  </div>
{/if}

<style>
  .acc { position: relative; }
  .avatar { width: 32px; height: 32px; border-radius: 50%; background: var(--accent); color: #000; font-weight: 800; border: 4px solid color-mix(in srgb, var(--bg) 60%, transparent); box-sizing: content-box; }
  .backdrop { position: fixed; inset: 0; z-index: 30; cursor: default; }
  .menu { position: absolute; right: 0; top: 46px; z-index: 31; min-width: 240px; background: var(--menu); border-radius: 6px; padding: 4px; box-shadow: 0 16px 24px var(--shadow-menu), 0 0 0 1px var(--menu-ring); }
  .who { padding: 10px 12px 2px; font-size: 14px; word-break: break-all; }
  .who small { display: block; color: var(--dim); font-size: 12px; }
  .state { padding: 0 12px 10px; font-size: 12px; color: var(--dim); border-bottom: 1px solid var(--menu-hover); }
  .menu button { display: flex; align-items: center; gap: 10px; width: 100%; padding: 12px; border-radius: 4px; font-size: 14px; text-align: left; }
  .menu button:hover { background: var(--menu-hover); }
  .del { display: block; padding: 10px 12px; border-radius: 4px; font-size: 13px; color: var(--dim); }
  .del:hover { background: var(--menu-hover); color: var(--danger); }
  .guest { display: flex; align-items: center; gap: 8px; }
  .reg { color: var(--dim); font-weight: 700; padding: 8px 12px; }
  .reg:hover { color: var(--text); transform: scale(1.04); }
  .login { background: var(--btn); color: var(--on-btn); font-weight: 700; padding: 10px 24px; border-radius: 999px; }
  .login:hover { transform: scale(1.04); }
</style>
