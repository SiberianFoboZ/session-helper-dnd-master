import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir:'tests',
  globalSetup:'./tests/setup.ts',
  workers:1,
  use:{
    baseURL:'http://127.0.0.1:18091',
    storageState:'test-results/.session.json',
    channel:process.env.BROWSER_CHANNEL || (process.platform==='win32'?'msedge':'chromium'),
    screenshot:'only-on-failure'
  }
})
