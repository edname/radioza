<script lang="ts">
  import { geek, toggleGeek, type GeekEvent } from '../lib/geek.svelte'
  import { player } from '../lib/player.svelte'
  import { i18n, t } from '../lib/i18n.svelte'
  import { locale } from '../lib/songs'

  // Geek skydelis virš grotuvo juostos: kelias stotis → serveris → naršyklė → ausys ir paskutinės minutės
  // serverio jungtys prie stoties (šokinėjimo gabalai su persidengimu – kaip jie „sulimpa“).
  const WIN = 60_000
  let now = $state(Date.now())
  $effect(() => {
    let raf = 0
    const tick = () => { now = Date.now() + geek.skew; raf = requestAnimationFrame(tick) }
    raf = requestAnimationFrame(tick)
    return () => cancelAnimationFrame(raf)
  })

  const d = $derived(geek.data)
  const uuid = $derived(player.station?.uuid) // ne pats objektas – grotuvas jį kartais pakeičia ta pačia stotimi
  $effect(() => { void uuid; laneOf.clear(); laneEnd = [0, 0] })
  const on = $derived(player.state === 'playing' || player.state === 'loading')
  const kb = (n: number) => (n >= 10240 ? Math.round(n / 1024) : (n / 1024).toFixed(1)) + ' KB'
  const sec = (n: number) => (i18n.lang === 'en' ? n.toFixed(1) : n.toFixed(1).replace('.', ',')) + ' s'

  const lag = $derived((d?.youLagSec ?? 0) + geek.ahead)
  // „Girdi“ linija stovi centre.
  // Centras – laiko taškas now − vėlavimas; vėlavimas matuojamas kas
  // sekundę, todėl švelninamas (~2 s), kad blokai slinktų tolygiai, o ne trūkčiotų. Kairėje – 30 s, kas jau girdėta,
  // dešinėje – kas jau gauta, bet dar negirdėta, ir „gyvai“ riba, už jos – tuščia.
  let ls = NaN, lsT = 0
  const center = $derived.by(() => {
    const target = d && on && d.you != null ? lag : Number.isFinite(ls) ? ls : 0
    const dt = lsT ? Math.min(1, Math.max(0, now - lsT) / 1000) : 1
    lsT = now
    if (!Number.isFinite(ls) || Math.abs(target - ls) > 5) ls = target
    else ls += (target - ls) * Math.min(1, dt / 2)
    return now - ls * 1000
  })
  const events = $derived((d?.events || []).filter((e) => end(e) > center - WIN / 2))
  const last = $derived(d?.events.length ? d.events[d.events.length - 1] : undefined)
  const lastGrab = $derived([...(d?.events || [])].reverse().find((e) => e.kind === 'grab'))
  // juostos: šokinėjimo gabalai (ir nepavykusios jungtys) persidengia laike – persidengiantis eina į žemesnę.
  // Juosta priskiriama vieną kartą ir prisimenama (ne pagal indeksą), kad seniems gabalams išeinant iš lango
  // likusieji nešokinėtų tarp juostų.
  const laneOf = new Map<number, number>()
  let laneEnd = [0, 0]
  const lane = (e: GeekEvent) => {
    let l = laneOf.get(e.at)
    if (l === undefined) {
      l = e.at >= laneEnd[0] ? 0 : e.at >= laneEnd[1] ? 1 : laneEnd[0] <= laneEnd[1] ? 0 : 1
      laneOf.set(e.at, l)
    }
    laneEnd[l] = Math.max(laneEnd[l], e.at + e.ms)
    return l
  }
  // vykstanti jungtis auga kiekvieną kadrą, ne kartą per sekundę
  const end = (e: GeekEvent) => (e.live ? Math.max(e.at + e.ms, now) : e.at + e.ms)
  // Pamirštami tik tie, kurių serveris nebeatsiunčia. Anksčiau – pagal pradžią (< now − 2 min): ilgiau nei 2 min.
  // trunkanti jungtis (ĮPRASTAS režimas) būdavo pamirštama kiekviename kadre ir perkeliama tai į viršutinę, tai į
  // apatinę eilutę – žalia juosta šokinėjo.
  const lanes = $derived.by(() => {
    const out = events.map(lane)
    const keep = new Set((d?.events || []).map((e) => e.at))
    for (const k of laneOf.keys()) if (!keep.has(k)) laneOf.delete(k)
    return out
  })

  const x = (t: number) => 50 + ((t - center) / WIN) * 100
  // tinklelis kas 5 s – slenka kartu su blokais
  const grid = $derived.by(() => {
    const g: number[] = []
    for (let t = Math.ceil((center - WIN / 2) / 5000) * 5000; t <= center + WIN / 2; t += 5000) g.push(x(t))
    return g
  })
  // gabalo vieta juostoje: [x0, x0+w] – jungtis; nauja dalis – dešinėje (nf dalis)
  const geom = (e: GeekEvent) => {
    const x0 = Math.max(0, x(e.at))
    const w = Math.max(0.35, x(end(e)) - x0)
    return { x0, w, nf: e.got ? e.new / e.got : 1 }
  }
  // „čia girdi“: kurį baitą dabar groja naršyklė = kiek tau išsiųsta − kas dar naršyklės buferyje;
  // randamas gabalas, kurio nauji baitai jį turi, ir vieta jame. Tarp užklausų juda garso greičiu.
  // Matavimas kas sekundę netikslus (naršyklės buferis, kbps) – linija juda garso greičiu ir tik švelniai
  // pataisoma pagal naują matavimą (didelis skirtumas – peršoka), kad netrūkčiotų atgal.
  let hb = 0, hbT = 0, hbAt = 0
  const heardByte = $derived.by(() => {
    if (!d || d.you == null || !on) return null
    const bps = (d.kbps || 128) * 125
    const t = now - geek.skew
    let p = hbT ? hb + (player.state === 'playing' ? ((t - hbT) / 1000) * bps : 0) : NaN
    if (geek.at !== hbAt) {
      hbAt = geek.at
      const m = d.you - geek.ahead * bps + (player.state === 'playing' ? ((t - geek.at) / 1000) * bps : 0)
      p = !Number.isFinite(p) || Math.abs(m - p) > 3 * bps ? m : p + (m - p) * 0.15
    }
    hb = p; hbT = t
    return p
  })
  // Kurį gabalą girdi (`cur`, baltas kontūras): kiekvieno gabalo naujų baitų pradžia (pos) ↦ jo naujos dalies pradžia (x).
  // Pati linija – centre (center), ne pagal šį x.
  const heard = $derived.by(() => {
    const b = heardByte
    if (b == null) return null
    const an: { p: number; x: number; i: number }[] = []
    let mx = -Infinity
    events.forEach((e, i) => {
      if (e.new <= 0) return
      const g = geom(e)
      mx = Math.max(mx, g.x0 + g.w * (1 - g.nf))
      an.push({ p: e.pos, x: mx, i })
    })
    if (!an.length) return null
    const le = events[an[an.length - 1].i]
    const lg = geom(le)
    an.push({ p: le.pos + le.new, x: Math.max(mx, lg.x0 + lg.w), i: -1 })
    for (let k = 0; k < an.length - 1; k++) {
      const a = an[k], z = an[k + 1]
      if (b >= a.p && b < z.p) {
        const e = events[a.i]
        const cur = b < e.pos + e.new ? a.i : -1
        return { x: a.x + ((b - a.p) / (z.p - a.p)) * (z.x - a.x), cur }
      }
    }
    return null
  })
  const color: Record<GeekEvent['kind'], string> = { flow: 'var(--g-flow)', end: 'var(--g-end)', freeze: 'var(--g-freeze)', grab: 'var(--g-grab)', fail: 'var(--g-fail)' }
  const label = (k: GeekEvent['kind']) => ({
    flow: t('srautas', 'stream'), end: t('baigėsi', 'ended'), freeze: t('užšalo', 'froze'), grab: t('gabalas', 'chunk'), fail: t('nepavyko', 'failed'),
  })[k]
  const title = (e: GeekEvent) =>
    `${new Date(e.at - geek.skew).toLocaleTimeString(locale())} · ${label(e.kind)} · ${(e.ms / 1000).toFixed(1)} s` +
    (e.got ? t(` · gauta ${kb(e.got)} · nauja ${kb(e.new)} · persidengė ${kb(e.overlap)}`, ` · got ${kb(e.got)} · new ${kb(e.new)} · overlap ${kb(e.overlap)}`) : '') +
    (e.wait ? t(` · atsakė po ${e.wait} ms`, ` · responded after ${e.wait} ms`) : '') +
    (e.gap ? t(' · NESUSIŪTA (tarpas)', ' · NOT STITCHED (gap)') : '') + (e.err ? ` · ${e.err}` : '')

  const spark = $derived.by(() => {
    const v = geek.kbps
    if (v.length < 2) return ''
    const mx = Math.max(160, ...v)
    return v.map((k, i) => `${(i / (v.length - 1)) * 100},${20 - (k / mx) * 18}`).join(' ')
  })
  const serverBuf = $derived(d ? Math.min(d.bufferedSec, 40) : 0)
</script>

<section class="geek dark" aria-label={t('Geek režimas', 'Geek mode')}>
  <div class="top">
    <span class="tag">GEEK</span>
    {#if !player.station}
      <span class="dim">{t('Paleisk stotį – matysi, kaip ji keliauja per serverį.', 'Play a station to see how it travels through the server.')}</span>
    {:else if on && !geek.relay}
      <span class="mode direct">{t('TIESIAI IŠ STOTIES', 'DIRECT FROM STATION')}</span><span class="dim">{t('serveris nedalyvauja (pvz. HLS ar https srautas)', 'server not involved (e.g. HLS or https stream)')}</span>
    {:else if geek.noHub || !d}
      <span class="dim">{on ? t('Laukiama serverio…', 'Waiting for server…') : t('Sustabdyta – serveris stoties dabar nelaiko', 'Paused – the server isn’t holding this station now')}</span>
    {:else}
      {#if d.mode === 'hop'}
        <span class="mode hop">{t('ŠOKINĖJIMAS', 'HOPPING')}</span>
        <span class="dim">{t(`jungtys užšąla – nauja kas ${sec(d.hopEveryMs / 1000)}, gabalai siuvami`, `connections freeze – new one every ${sec(d.hopEveryMs / 1000)}, chunks stitched`)}</span>
      {:else}
        <span class="mode normal">{t('ĮPRASTAS', 'NORMAL')}</span><span class="dim">{t('viena jungtis su stotimi', 'one connection to the station')}</span>
      {/if}
      <span class="grow"></span>
      <span class="num"><b>{d.kbps}</b> kbps</span>
      <svg class="spark" viewBox="0 0 100 20" preserveAspectRatio="none" aria-hidden="true"><polyline points={spark} /></svg>
      <span class="num"><b>{d.connPerMin}</b> {t('jungt./min', 'conn/min')}</span>
      <span class="num"><b>{d.listeners}</b> {t('klaus.', 'listen.')}</span>
    {/if}
    {#if !d}<span class="grow"></span>{/if}
    <button class="x" onclick={toggleGeek} aria-label={t('Išjungti geek režimą', 'Turn off geek mode')} title={t('Išjungti (G)', 'Turn off (G)')}>✕</button>
  </div>

  {#if d && geek.relay}
    <div class="pipe">
      <div class="node"><span class="k">{t('STOTIS', 'STATION')}</span><span class="v">{player.station?.name}</span></div>
      <div class="arrow" class:hop={d.mode === 'hop'}><i></i></div>
      <div class="node wide">
        <span class="k">{t('SERVERIS · buferis', 'SERVER · buffer')}</span>
        <span class="bar"><span style="width:{(serverBuf / 40) * 100}%"></span></span>
        <span class="v">{sec(d.bufferedSec)}</span>
      </div>
      <div class="arrow"><i></i></div>
      <div class="node wide">
        <span class="k">{t('TAVO NARŠYKLĖ · į priekį', 'YOUR BROWSER · ahead')}</span>
        <span class="bar you"><span style="width:{(Math.min(geek.ahead, 40) / 40) * 100}%"></span></span>
        <span class="v">{sec(geek.ahead)}</span>
      </div>
      <div class="arrow"><i></i></div>
      <div class="node"><span class="k">{t('GIRDI', 'YOU HEAR')}</span><span class="v">{t(`≈ ${sec(lag)} vėliau`, `≈ ${sec(lag)} behind`)}</span></div>
    </div>

    <div class="lane-wrap">
      <svg class="lanes" viewBox="0 0 100 40" preserveAspectRatio="none" role="img" aria-label={t('Serverio jungtys prie stoties per paskutinę minutę', 'Server connections to the station over the last minute')}>
        {#each grid as g}<line x1={g} x2={g} y1="0" y2="40" class="grid" />{/each}
        {#if x(now) < 100}<rect x={x(now)} y="0" width={100 - x(now)} height="40" class="future" /><line x1={x(now)} x2={x(now)} y1="0" y2="40" class="edge" />{/if}
        {#each events as e, i (e.at + ':' + i)}
          {@const { x0, w, nf } = geom(e)}
          {@const y = 4 + lanes[i] * 17}
          <g>
            <title>{title(e)}</title>
            <rect x={x0} y={y} width={w} height="14" rx="0.4" fill={color[e.kind]} opacity="0.35" />
            <rect x={x0 + w * (1 - nf)} y={y} width={w * nf} height="14" rx="0.4" fill={color[e.kind]} class:cur={heard?.cur === i} />
            {#if e.gap}<rect x={x0} y={y - 2} width="0.4" height="18" fill="var(--g-fail)" />{/if}
          </g>
        {/each}
      </svg>
      <div class="hear" class:off={!heard} title={t('Čia tu dabar girdi – blokai slenka pro šią liniją', 'This is what you hear now – blocks scroll past this line')}><span>{t('girdi', 'you hear')}</span></div>
      {#if x(now) < 97}<div class="live-l" style="left:{x(now)}%">{t('gyvai', 'live')}</div>{/if}
      <div class="axis"><span>−30 s</span><span>−15 s</span><span class="mid">0</span><span>+15 s</span><span>+30 s</span></div>
    </div>

    <div class="foot">
      <span class="legend"><i style="background:var(--g-flow)"></i>{t('srautas', 'stream')} <i style="background:var(--g-grab)"></i>{t('gabalas', 'chunk')} <i style="background:var(--g-freeze)"></i>{t('užšalo', 'froze')} <i style="background:var(--g-fail)"></i>{t('klaida', 'error')} <i class="ghost"></i>{t('persidengė (praleista)', 'overlap (skipped)')} <i class="you-l"></i>{t('čia girdi', 'you hear')}</span>
      <span class="grow"></span>
      {#if d.mode === 'hop' && lastGrab}
        <span class="readout">{t('paskutinis gabalas: gauta', 'last chunk: got')} <b>{kb(lastGrab.got)}</b> → {t('nauja', 'new')} <b class="n">{kb(lastGrab.new)}</b> + {t('persidengė', 'overlap')} <b class="o">{kb(lastGrab.overlap)}</b> {lastGrab.gap ? t('· ✕ tarpas', '· ✕ gap') : t('· ✓ susiūta', '· ✓ stitched')}</span>
      {:else if last}
        <span class="readout">{t('jungtis', 'connection')}: {label(last.kind)} · {t('gauta', 'got')} <b>{kb(last.got)}</b> {t('per', 'in')} {sec(last.ms / 1000)}</span>
      {/if}
    </div>
  {/if}
</section>

<style>
  .geek {
    --g-flow: #1ed760; --g-grab: #4ea1ff; --g-freeze: #ff9f43; --g-fail: #ff5c5c; --g-end: #8a8a8a;
    background: #0b0b0b; border: 1px solid #262626; border-radius: 8px; margin: 0 8px 6px; padding: 10px 14px 8px;
    font-size: 12px; color: var(--text); font-variant-numeric: tabular-nums;
  }
  .top { display: flex; align-items: center; gap: 10px; min-height: 22px; }
  .tag { font: 700 10px/1 ui-monospace, SFMono-Regular, Menlo, monospace; letter-spacing: .12em; background: var(--accent); color: #000; padding: 4px 6px; border-radius: 4px; }
  .mode { font: 700 11px/1 ui-monospace, SFMono-Regular, Menlo, monospace; padding: 4px 7px; border-radius: 4px; letter-spacing: .04em; }
  .mode.hop { background: color-mix(in srgb, var(--g-grab) 22%, transparent); color: var(--g-grab); }
  .mode.normal { background: color-mix(in srgb, var(--g-flow) 20%, transparent); color: var(--g-flow); }
  .mode.direct { background: #2a2a2a; color: var(--dim); }
  .dim { color: var(--dim); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .grow { flex: 1; }
  .num { color: var(--dim); white-space: nowrap; } .num b { color: var(--text); font-weight: 700; }
  .spark { width: 70px; height: 18px; } .spark polyline { fill: none; stroke: var(--accent); stroke-width: 1.5; vector-effect: non-scaling-stroke; }
  .x { color: var(--dim); padding: 2px 6px; border-radius: 4px; } .x:hover { color: var(--text); background: #1f1f1f; }

  .pipe { display: flex; align-items: center; gap: 6px; margin-top: 10px; }
  .node { display: flex; flex-direction: column; gap: 3px; background: #151515; border: 1px solid #242424; border-radius: 6px; padding: 6px 9px; min-width: 0; }
  .node.wide { flex: 1; }
  .node:first-child { max-width: 180px; }
  .k { font: 600 9.5px/1 ui-monospace, SFMono-Regular, Menlo, monospace; letter-spacing: .08em; color: var(--dim); }
  .v { font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .bar { height: 5px; background: #262626; border-radius: 3px; overflow: hidden; }
  .bar span { display: block; height: 100%; background: var(--g-flow); border-radius: 3px; transition: width .4s; }
  .bar.you span { background: var(--accent); }
  .arrow { width: 26px; height: 2px; background: #333; position: relative; overflow: hidden; flex: none; }
  .arrow i { position: absolute; top: 0; left: -40%; width: 40%; height: 100%; background: var(--g-flow); animation: flow 1.1s linear infinite; }
  .arrow.hop i { background: var(--g-grab); animation-duration: 1.5s; }
  @keyframes flow { to { left: 100%; } }

  .lane-wrap { margin-top: 10px; position: relative; }
  .hear { position: absolute; left: 50%; top: -3px; height: 46px; width: 2px; margin-left: -1px; background: var(--accent); box-shadow: 0 0 6px var(--accent); pointer-events: none; }
  .hear span { position: absolute; top: -13px; left: 50%; transform: translateX(-50%); font: 700 9px/1 ui-monospace, SFMono-Regular, Menlo, monospace; letter-spacing: .06em; color: var(--accent-text); white-space: nowrap; }
  .hear.off { opacity: .35; box-shadow: none; }
  .live-l { position: absolute; top: 41px; transform: translateX(-50%); font: 9px/1 ui-monospace, SFMono-Regular, Menlo, monospace; color: #6a6a6a; pointer-events: none; }
  .future { fill: #0b0b0b; }
  .edge { stroke: #3a3a3a; stroke-width: 1; stroke-dasharray: 2 2; vector-effect: non-scaling-stroke; }
  .lanes { width: 100%; height: 40px; display: block; background: #111; border-radius: 4px; }
  .grid { stroke: #222; stroke-width: 1; vector-effect: non-scaling-stroke; }
  .cur { stroke: #fff; stroke-width: 1.5; vector-effect: non-scaling-stroke; }
  .axis { display: flex; justify-content: space-between; color: #6a6a6a; font: 10px/1.6 ui-monospace, SFMono-Regular, Menlo, monospace; }

  .axis .mid { color: var(--accent-text); }
  .foot { display: flex; align-items: center; gap: 10px; margin-top: 2px; color: var(--dim); font-size: 11px; }
  .legend { display: flex; align-items: center; gap: 5px; white-space: nowrap; }
  .legend i { display: inline-block; width: 10px; height: 8px; border-radius: 2px; margin-left: 6px; }
  .legend i:first-child { margin-left: 0; }
  .legend i.ghost { background: var(--g-grab); opacity: .35; }
  .legend i.you-l { width: 2px; height: 10px; background: var(--accent); }
  .readout { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .readout b { color: var(--text); } .readout .n { color: var(--g-grab); } .readout .o { color: #7d8fa6; }
  @media (prefers-reduced-motion: reduce) { .arrow i { animation: none; } }
</style>
