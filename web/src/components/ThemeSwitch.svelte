<script lang="ts">
  import { t } from '../lib/i18n.svelte'
  import { nextTheme, theme } from '../lib/theme.svelte'
  import Icon from './Icon.svelte'

  // Temos perjungiklis (viršutinė juosta šalia paskyros; telefone – pradžios antraštė ir biblioteka):
  // vienas mygtukas, sukasi auto → šviesi → tamsi → auto; ikona rodo dabartinį režimą.
  // text – su užrašu (bibliotekos nustatymų eilutė), be jo – apvalus 32 px kaip paskyros mygtukas.
  let { text = false }: { text?: boolean } = $props()
  const icon = $derived(theme.mode === 'light' ? 'sun' : theme.mode === 'dark' ? 'moon' : 'contrast')
  const name = $derived(theme.mode === 'light' ? t('šviesi', 'light') : theme.mode === 'dark' ? t('tamsi', 'dark') : t('kaip įrenginyje', 'system'))
  const next = $derived(theme.mode === 'auto' ? t('šviesi', 'light') : theme.mode === 'light' ? t('tamsi', 'dark') : t('kaip įrenginyje', 'system'))
  const label = $derived(`${t('Tema', 'Theme')}: ${name}`)
</script>

<button class="theme-sw" class:text onclick={nextTheme} aria-label={label} title="{label} – {t('paspaudus', 'click for')}: {next}">
  <Icon name={icon} size={text ? 16 : 18} />{#if text}<span>{name}</span>{/if}
</button>

<style>
  .theme-sw { width: 32px; height: 32px; flex: none; border-radius: 50%; background: var(--round); color: var(--text); display: grid; place-items: center; transition: transform .1s; }
  .theme-sw:hover { transform: scale(1.06); }
  .text { width: auto; height: auto; display: inline-flex; align-items: center; gap: 6px; padding: 5px 10px; border-radius: 999px; background: var(--card); color: var(--dim); font-size: 13px; font-weight: 600; }
  .text:hover { color: var(--text); transform: none; }
</style>
