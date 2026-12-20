import { defineConfig } from '@playwright/test'

const local=process.env.TEST_LOCAL==='1'
export default defineConfig({
  testDir:'tests',
  globalSetup:local?undefined:'./tests/setup.ts',
  testIgnore:local?'**/auth.spec.ts':'**/local.spec.ts',
  workers:1,
  use:{
    baseURL:'http://127.0.0.1:18091',
    storageState:local?undefined:'test-results/.session.json',
    channel:process.env.BROWSER_CHANNEL || (process.platform==='win32'?'msedge':'chromium'),
    screenshot:'only-on-failure'
  }
})
