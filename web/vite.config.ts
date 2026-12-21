import { defineConfig } from 'vite'
import { svelte } from '@sveltejs/vite-plugin-svelte'

// Kuriant: /v1 (API, srautai, SSE) – į tikrą serverį radioza.lt (slapukas „rz“ tinka ir localhost).
// RADIOZA_API=http://127.0.0.1:8091 – vietinis serveris (paskyrų bandymai be tikro serverio duomenų).
const api = { target: process.env.RADIOZA_API || 'https://radioza.lt', changeOrigin: true, secure: true }
// Su vietiniu serveriu – ir jo puslapiai (stotis /lt/zipfm, šalis /lt, sitemap.xml), kaip Caddyfile @station.
const proxy = { '/v1': api, ...(process.env.RADIOZA_API ? { '^/([a-z]{2}(/[a-z0-9-]*)?|sitemap\\.xml)(\\?.*)?$': api } : {}) }

export default defineConfig({
  plugins: [svelte()],
  server: { port: 5173, proxy },
  // Tokia pati CSP kaip Caddyfile – surinkta versija tikrinama su ja.
  preview: { port: 4173, proxy, headers: { 'Content-Security-Policy': "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https: data:; media-src 'self' https:; connect-src 'self' https://*.api.radio-browser.info; object-src 'none'; base-uri 'none'; frame-ancestors 'none'" } },
  build: { target: 'es2020', outDir: 'dist', assetsDir: 'assets', sourcemap: false },
})
