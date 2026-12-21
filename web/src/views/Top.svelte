<script lang="ts">
  import { radiozaTop, type Period, type Ranked } from '../lib/api'
  import { play, player, toggle } from '../lib/player.svelte'
  import { listeners } from '../lib/text'
  import Icon from '../components/Icon.svelte'
  import { t } from '../lib/i18n.svelte'
  import StationRow from '../components/StationRow.svelte'

  let { period }: { period: Period } = $props()
  let rows = $state<Ranked[] | null>(null)
  let err = $state(false)
  let range = $state('')
  let min = $state(10)

  const TABS = $derived<[Period, string][]>([['day', t('Šiandien', 'Today')], ['week', t('Savaitė', 'Week')], ['month', t('Mėnuo', 'Month')]])
  const LABEL = $derived<Record<Period, string>>({ day: t('šiandien', 'today'), week: t('per 7 dienas', 'in the last 7 days'), month: t('per 30 dienų', 'in the last 30 days') })

  $effect(() => {
    const p = period
    rows = null
    err = false
    radiozaTop(p, 100)
      .then((r) => {
        if (p !== period) return
        rows = r.ranked
        min = r.top.minMinutes
        range = r.top.from === r.top.to ? r.top.to : `${r.top.from} – ${r.top.to}`
      })
      .catch(() => (err = true))
  })

  const list = $derived((rows || []).map((r) => r.station))
  const mine = $derived(!!player.station && list.some((s) => s.uuid === player.station!.uuid))
  const on = $derived(mine && (player.state === 'playing' || player.state === 'loading'))
  const playAll = () => (mine ? toggle() : list.length && play(list[0], list))
</script>

<div class="top">
  <header>
    <div class="art"><Icon name="trending" size={84} stroke={2.4} /></div>
    <div class="ht">
      <small>{t('RadioZA statistika', 'RadioZA stats')}</small>
      <h1>{t('Populiariausios', 'Top stations')}</h1>
      <p>{t('Daugiausia klausytojų RadioZA', 'Most listeners on RadioZA')} {LABEL[period]}{range ? ` · ${range}` : ''}. {t(`Skaičiuojamas klausytojas, klausęsis stoties bent ${min} min. per parą.`, `A listener counts after listening to a station for at least ${min} min in a day.`)}</p>
    </div>
  </header>

  <div class="bar">
    <button class="big" onclick={playAll} disabled={!list.length} aria-label={on ? t('Pauzė', 'Pause') : t('Groti', 'Play')}><Icon name={on ? 'pause' : 'play'} size={26} /></button>
    <div class="tabs" role="tablist">
      {#each TABS as [p, name]}<a href="#/top/{p}" role="tab" aria-selected={p === period} class:on={p === period}>{name}</a>{/each}
    </div>
  </div>

  <div class="rows" style="--last:130px">
    {#if err}<p class="dim">{t('Statistikos įkelti nepavyko.', 'Couldn’t load the stats.')}</p>
    {:else if rows === null}<p class="dim">{t('Įkeliama…', 'Loading…')}</p>
    {:else if !rows.length}<p class="dim">{t(`Dar renkama – sąrašas atsiras, kai kas nors paklausys stoties bent ${min} min.`, `Still collecting – the list will appear once someone listens to a station for at least ${min} min.`)}</p>
    {:else}
      {#each rows as r, i (r.station.uuid)}<StationRow station={r.station} n={i + 1} {list} note={listeners(r.listens)} />{/each}
    {/if}
  </div>
</div>

<style>
  .top { margin: -64px -12px 0; --c: #b5452a; --h: color-mix(in srgb, var(--c) var(--wash), var(--panel)); }
  header { display: flex; align-items: flex-end; gap: 24px; padding: 88px 24px 24px; background: linear-gradient(180deg, var(--h), color-mix(in srgb, var(--h) 45%, var(--panel))); }
  .art { width: 232px; height: 232px; flex: none; display: grid; place-items: center; border-radius: 4px; box-shadow: 0 4px 60px var(--shadow);
         background: linear-gradient(135deg, #ff7a45, #7a1f5c); color: #fff; }
  small { font-size: 14px; font-weight: 700; }
  .ht { min-width: 0; }
  h1 { font-size: clamp(32px, 4.6vw, 72px); overflow-wrap: anywhere; line-height: 1.05; margin: 6px 0 12px; letter-spacing: -.04em; font-weight: 900; }
  p { margin: 0; font-size: 14px; color: color-mix(in srgb, var(--text) 85%, transparent); max-width: 640px; }
  .bar { display: flex; align-items: center; gap: 24px; padding: 24px; background: linear-gradient(180deg, color-mix(in srgb, var(--h) 30%, var(--panel)), transparent 232px); }
  .big { width: 56px; height: 56px; border-radius: 50%; background: var(--accent); color: #000; display: grid; place-items: center; flex: none; }
  .big:disabled { opacity: .4; }
  .tabs { display: flex; gap: 8px; }
  .tabs a { padding: 6px 14px; border-radius: 999px; background: color-mix(in srgb, var(--text) 10%, transparent); font-size: 14px; font-weight: 600; }
  .tabs a:hover { background: color-mix(in srgb, var(--text) 18%, transparent); }
  .tabs a.on { background: var(--btn); color: var(--on-btn); }
  .rows { padding: 0 12px 24px; }
  .dim { color: var(--dim); padding: 8px 12px; }
  @media (max-width: 760px) {
    .top { margin: -8px -16px 0; }
    header { flex-direction: column; align-items: flex-start; gap: 16px; padding: 24px 16px 16px; }
    .art { width: 160px; height: 160px; align-self: center; }
    h1 { font-size: 30px; margin: 4px 0 6px; }
    .bar { padding: 8px 16px 16px; }
    .rows { padding: 0 16px 24px; }
  }
</style>
