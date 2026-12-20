import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir:'tests',
  workers:1,
  use:{
    baseURL:'http://127.0.0.1:18091',
    channel:process.env.BROWSER_CHANNEL || (process.platform==='win32'?'msedge':'chromium'),
    screenshot:'only-on-failure'
  }
})
