import { defineConfig } from '@playwright/test';

// Uses installed browsers only. Never downloads browsers or changes OS settings.
const targets = [
  { name: 'chrome', channel: 'chrome' },
  { name: 'edge', channel: 'msedge' },
  { name: 'firefox', browserName: 'firefox', launchOptions: process.env.FIREFOX_EXECUTABLE
    ? { executablePath: process.env.FIREFOX_EXECUTABLE } : {} }
];
const resolutions = [{ width: 1366, height: 768 }, { width: 1920, height: 1080 }];
export default defineConfig({
  testDir: './browser',
  testMatch: '**/*.spec.mjs',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  outputDir: './browser-results',
  reporter: [
    ['list'],
    ['json', { outputFile: './browser-results/results.json' }],
    ['html', { outputFolder: './browser-report', open: 'never' }]
  ],
  use: {
    baseURL: 'http://127.0.0.1:4175',
    locale: 'ru-RU', timezoneId: 'UTC', deviceScaleFactor: 1,
    serviceWorkers: 'block', trace: 'retain-on-failure', screenshot: 'only-on-failure'
  },
  projects: targets.flatMap(({ name, ...target }) => resolutions.map(viewport => ({
    name: `${name}-${viewport.width}x${viewport.height}`,
    use: { ...target, viewport, screen: viewport }
  }))),
  webServer: {
    command: 'node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 4175 --strictPort',
    url: 'http://127.0.0.1:4175',
    reuseExistingServer: false
  }
});
