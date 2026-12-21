<script lang="ts">
  // Grojimo indikatorius (stulpeliai).
</script>

<span class="eq" aria-hidden="true"><i></i><i></i><i></i><i></i></span>

<style>
  .eq { display: inline-flex; align-items: flex-end; gap: 2px; height: 14px; }
  i { width: 3px; background: var(--accent); border-radius: 1px; animation: b 1s ease-in-out infinite; }
  i:nth-child(2) { animation-delay: -.4s; } i:nth-child(3) { animation-delay: -.7s; } i:nth-child(4) { animation-delay: -.2s; }
  @keyframes b { 0%, 100% { height: 25%; } 50% { height: 100%; } }
  @media (prefers-reduced-motion: reduce) { i { animation: none; height: 60%; } }
</style>
