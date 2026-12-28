import { defineConfig } from '@playwright/test'
export default defineConfig({
  testDir: './tests', timeout: 120_000, expect: { timeout: 30_000 }, fullyParallel: false, workers: 1,
  use: {
    baseURL: process.env.GATEKEEPER_FRONTEND_URL || 'http://127.0.0.1:5173',
    browserName: 'chromium',
    launchOptions: { ...(process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH ? { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH } : {}) },
    trace: 'off',
  },
})
