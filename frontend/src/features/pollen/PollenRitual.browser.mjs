import assert from 'node:assert/strict';
import { log } from 'node:console';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { URL } from 'node:url';
import { chromium } from 'playwright';
import { createServer } from 'vite';
const cacheDir = await mkdtemp(join(tmpdir(), 'seasonplan-pollen-browser-'));
const origin = 'http://127.0.0.1:4276';
const id = '11111111-1111-4111-8111-111111111111';
const prefix = `/season-plans/${id}`;
const roles = ['TALENT_COORDINATOR', 'POLLEN_GUARDIAN', 'FAIRY_PLANNER', 'CHIEF_GUARDIAN'];
const plan = { id, status: 'APPROVED', createdBy: 'egor', seasonType: 'SPRING', targetTerritories: ['Северный лес'], readinessChecklist: [{ key: 'roles-reviewed', complete: false }] };
const reservation = { id: '22222222-2222-4222-8222-222222222222', seasonPlanId: id, status: 'PENDING', requestedAmount: 100 };
const endpoints = {
  '/auth/me': { id: 'egor', displayName: 'Егор', roles }, '/auth/csrf': { token: 'test', headerName: 'X-XSRF-TOKEN' },
  [prefix]: plan, [`${prefix}/pollen-resources`]: { materialRevision: 3, latest: reservation },
  '/pollen-capacity': { availableGrams: 250 }, [`${prefix}/pollen-usage`]: { actualGrams: 80, confirmedGrams: 100 },
  [`${prefix}/pollen-demand`]: { estimate: { grams: 77.125 } },
  [`${prefix}/readiness`]: { ready: false, errors: { 'pollen-confirmed': ['readiness requirement is not satisfied'] } },
  [`${prefix}/ritual-sessions`]: [{ id: '33333333-3333-4333-8333-333333333333', attempt: 1, result: 'FAILED',
    startedAt: '2027-03-01T10:00:28Z', completedAt: '2027-03-01T10:15:30Z', participants: [],
    events: [{ occurredAt: '2027-03-01T10:00:31Z', type: 'LAUNCH_VALIDATED', payload: 'Проверены условия запуска' }] }],
  [`${prefix}/required-work`]: []
};
let server;
let browser;
try {
  server = await createServer({ configLoader: 'native', cacheDir, server: { host: '127.0.0.1', port: 4276, strictPort: true } });
  await server.listen();
  browser = await chromium.launch({ channel: 'chrome' });
  for (const viewport of [{ width: 1366, height: 768 }, { width: 390, height: 844 }]) {
    const page = await browser.newPage({ viewport });
    page.setDefaultTimeout(5000);
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/*', route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin) return route.abort();
      if (!url.pathname.startsWith('/api/')) return route.continue();
      const key = url.pathname.slice(4);
      if (Object.hasOwn(endpoints, key)) return route.fulfill({ json: endpoints[key] });
      errors.push(`Unexpected request: ${key}`);
      return route.abort();
    });
    await page.goto(`${origin}${prefix}/pollen`);
    const request = page.getByRole('heading', { name: 'Расчёт и запрос' });
    const decision = page.getByRole('heading', { name: 'Решение по заявке' });
    await request.waitFor();
    const a = await request.boundingBox();
    const b = await decision.boundingBox();
    if (viewport.width > 800) {
      assert.equal(a.y, b.y, 'request and decision should align on desktop');
      assert.ok(b.x > a.x);
    } else assert.ok(b.y > a.y && b.x === a.x, 'request and decision should stack on mobile');
    const primary = page.getByRole('button', { name: 'Запросить резерв' });
    assert.ok((await primary.boundingBox()).y < viewport.height, `primary action below first viewport: ${(await primary.boundingBox()).y}`);
    assert.equal(await page.getByRole('heading', { level: 1 }).count(), 1);
    await page.getByRole('button', { name: 'Рассчитать потребность' }).press('Enter');
    await page.waitForFunction(() => globalThis.document.activeElement?.value === '77,125');
    assert.equal(await page.getByRole('button', { name: 'Подтвердить резерв' }).isDisabled(), true);
    assert.match(await page.getByRole('main').innerText(), /Израсходовано не менее 80%/);
    assert.doesNotMatch(await page.getByRole('main').innerText(), /22222222-2222/);
    assert.equal(await page.evaluate(() => globalThis.document.documentElement.scrollWidth <= globalThis.innerWidth), true);
    await page.getByRole('navigation', { name: 'Разделы сезона' }).getByRole('link', { name: 'Подготовка' }).click();
    await page.waitForURL(`**${prefix}/preparation`);
    await page.getByRole('navigation', { name: 'Разделы сезона' }).getByRole('link', { name: 'Ритуал', exact: true }).click();
    const launch = page.getByRole('button', { name: 'Начать ритуал' });
    await launch.waitFor();
    assert.equal(await launch.isDisabled(), true);
    const blocker = await launch.getAttribute('aria-describedby');
    assert.match(await page.locator(`#${blocker}`).innerText(), /Резерв пыльцы не подтверждён/);
    const execution = await page.getByRole('heading', { name: 'Запуск', exact: true }).boundingBox();
    const sanction = await page.getByRole('heading', { name: 'Санкция Главного хранителя' }).boundingBox();
    if (viewport.width > 800) assert.equal(execution.y, sanction.y, 'launch and sanction should align on desktop');
    else assert.ok(sanction.y > execution.y && sanction.x === execution.x);
    assert.equal(await page.evaluate(() => globalThis.document.documentElement.scrollWidth <= globalThis.innerWidth), true);
    await page.getByText('Участники и протокол').click();
    assert.match(await page.getByRole('main').innerText(), /01\.03\.2027, 10:00 \(UTC\) · Запуск проверен/);
    assert.equal(await page.evaluate(() => globalThis.document.documentElement.scrollWidth <= globalThis.innerWidth), true);
    assert.deepEqual(errors, []);
    log(`${viewport.width}x${viewport.height}: navigation, focused estimate, reserve separation, blockers and no overflow passed`);
    await page.close();
  }
} finally {
  await browser?.close();
  await server?.close();
  await rm(cacheDir, { recursive: true, force: true });
}
