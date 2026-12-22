import assert from 'node:assert/strict';
import { log } from 'node:console';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { URL } from 'node:url';
import { chromium } from 'playwright';
import { createServer } from 'vite';

const cacheDir = await mkdtemp(join(tmpdir(), 'seasonplan-date-time-'));
const origin = 'http://127.0.0.1:4262';
const path = '/date-time-test.html';
const fixture = `<!doctype html>
<html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"></head>
<body><main id="root" class="page-shell"></main><script type="module">
import React, { useState } from 'react';
import { createRoot } from 'react-dom/client';
import '/src/styles/global.css';
import { DateTimePeriod } from '/src/components/dateTime/DateTimeField.jsx';
const e = React.createElement;
function Example() {
  const [value, onChange] = useState({start: '2027-03-30T09:30:25', end: '2027-04-03T10:00'});
  return e('form', { className: 'card', style: { maxWidth: '34rem' } },
    e(DateTimePeriod, { label: 'Период наблюдений', value, onChange }));
}
createRoot(document.getElementById('root')).render(e(Example));
</script></body></html>`;

let server;
let browser;
try {
  server = await createServer({ configLoader: 'native', cacheDir,
    server: { host: '127.0.0.1', port: 4262, strictPort: true } });
  await server.listen();
  browser = await chromium.launch({ channel: 'chrome' });
  for (const [width, height] of [[390, 844], [1366, 768], [1920, 1080]]) {
    const page = await browser.newPage({ viewport: { width, height }, hasTouch: width === 390 });
    try {
      await page.route('**/*', async route => {
        const url = new URL(route.request().url());
        if (url.origin !== origin || url.pathname.startsWith('/api/')) return route.abort();
        if (url.pathname === path) {
          return route.fulfill({ contentType: 'text/html', body: await server.transformIndexHtml(path, fixture) });
        }
        return route.continue();
      });
      await page.goto(`${origin}${path}`);
      const opener = page.getByRole('button', { name: 'Календарь: Период наблюдений' });
      await opener.waitFor({ timeout: 5000 });
      assert.equal(await page.evaluate(() => globalThis.document.documentElement.scrollWidth <= globalThis.innerWidth),
        true, `${width}: closed control causes document overflow`);
      if (width === 390) await opener.tap();
      else await opener.press('Enter');
      const calendar = page.getByRole('dialog');
      await calendar.getByRole('button', { name: 'Следующий месяц' }).click();
      const target = calendar.getByRole('button', { name: '3 апреля 2027 г.', exact: true });
      assert.equal(await target.locator('..').getAttribute('aria-selected'), 'true');
      assert.equal(await page.evaluate(() => globalThis.document.documentElement.scrollWidth <= globalThis.innerWidth), true, `${width}: document overflow`);
      const bounds = await calendar.boundingBox();
      assert.ok(bounds && bounds.x >= 0 && bounds.x + bounds.width <= width, `${width}: popup outside viewport`);
      assert.ok((await target.boundingBox()).height >= 32, `${width}: day target too small`);
      const nextDay = calendar.getByRole('button', { name: '4 апреля 2027 г.', exact: true });
      const priorDay = calendar.getByRole('button', { name: '2 апреля 2027 г.', exact: true });
      assert.equal((await priorDay.boundingBox()).y, (await target.boundingBox()).y, `${width}: days not aligned in a week`);
      assert.ok((await nextDay.boundingBox()).x > (await target.boundingBox()).x, `${width}: weekdays not in columns`);
      await target.press('Escape');
      assert.equal(await calendar.count(), 0);
      assert.equal(await opener.evaluate(element => element === globalThis.document.activeElement), true);
      log(`${width}x${height}: popup, highlighted range, focus, no document overflow`);
    } finally {
      await page.close();
    }
  }
} finally {
  await browser?.close();
  await server?.close();
  await rm(cacheDir, { recursive: true, force: true });
}
