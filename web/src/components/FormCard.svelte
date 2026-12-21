<script lang="ts">
  import type { Snippet } from 'svelte'
  import Icon from './Icon.svelte'

  // Paskyros formų kortelė (prisijungimas, registracija, slaptažodis, ištrynimas): ženklas ir bendras laukų stilius.
  let { children }: { children: Snippet } = $props()
</script>

<div class="auth">
  <div class="card">
    <span class="mark"><Icon name="globe" size={30} /></span>
    {@render children()}
  </div>
</div>

<style>
  .auth { display: grid; place-items: start center; padding: 24px 0 48px; }
  .card { width: 100%; max-width: 440px; background: linear-gradient(180deg, var(--card), var(--panel)); border-radius: 12px; padding: 32px 28px; text-align: center; }
  .mark { width: 56px; height: 56px; border-radius: 14px; background: #1f4fd1; color: #fff; display: inline-grid; place-items: center; }
  .card :global {
    h1 { font-size: 26px; letter-spacing: -.02em; margin: 16px 0 6px; }
    .sub { color: var(--dim); margin: 0 0 22px; font-size: 15px; }
    form { display: flex; flex-direction: column; gap: 16px; text-align: left; }
    label { display: flex; flex-direction: column; gap: 6px; font-size: 14px; font-weight: 700; }
    label small { font-weight: 400; color: var(--dim); }
    input:not([type='checkbox']) { background: var(--input); border: 1px solid var(--outline-2); border-radius: 6px; color: var(--text); font: inherit; font-size: 16px; padding: 12px 14px; width: 100%; }
    input:focus { outline: none; border-color: var(--text); box-shadow: 0 0 0 1px var(--text); }
    .err { color: var(--danger); margin: 0; font-size: 14px; }
    .btn { display: block; width: 100%; background: var(--accent); color: #000; font-weight: 700; font-size: 16px; padding: 14px; border-radius: 999px; text-align: center; margin-top: 4px; }
    .btn:hover:not(:disabled) { transform: scale(1.02); }
    .btn:disabled { opacity: .6; }
    .switch { color: var(--dim); font-size: 14px; margin: 22px 0 0; }
    .switch a { color: var(--text); text-decoration: underline; font-weight: 700; }
  }
</style>
