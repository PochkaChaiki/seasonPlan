import assert from 'node:assert/strict';
import { log } from 'node:console';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { URL } from 'node:url';
import { chromium } from 'playwright';
import { createServer } from 'vite';

const cacheDir = await mkdtemp(join(tmpdir(), 'seasonplan-accounts-'));
const origin = 'http://127.0.0.1:4273';
const admin = { id: 'admin', username: 'admin', displayName: 'Администратор', administrator: true, roles: [], enabled: true };
const account = { id: 'fairy', username: 'long.test.login.for.local.synthetic.browser',
  displayName: 'Анна Александровна — участник подготовки сезона', roles: ['FAIRY_PLANNER', 'POLLEN_GUARDIAN'], enabled: true, administrator: false };

async function fits(page, locator, width, height, label) {
  const bounds = await locator.boundingBox();
  assert.ok(bounds && bounds.x >= 0 && bounds.x + bounds.width <= width && bounds.y + bounds.height <= height, `${label} outside viewport at ${width}×${height}: ${JSON.stringify(bounds)}`);
  assert.equal(await page.evaluate(() => globalThis.document.documentElement.scrollWidth <= globalThis.innerWidth), true, `${label} causes horizontal overflow`);
}

let server;
let browser;
try {
  server = await createServer({ configLoader: 'native', cacheDir, server: { host: '127.0.0.1', port: 4273, strictPort: true } });
  await server.listen();
  browser = await chromium.launch({ channel: 'chrome' });
  for (const [width, height] of [[390, 844], [1366, 768], [1920, 1080]]) {
    const page = await browser.newPage({ viewport: { width, height } });
    page.setDefaultTimeout(5000);
    try {
      let authenticated = true;
      await page.route('**/*', route => {
        const url = new URL(route.request().url());
        if (url.origin !== origin) return route.abort();
        if (!url.pathname.startsWith('/api/')) return route.continue();
        if (route.request().method() !== 'GET') return route.abort();
        if (url.pathname === '/api/auth/csrf') return route.fulfill({ json: { token: 'csrf', headerName: 'X-XSRF-TOKEN' } });
        if (url.pathname === '/api/auth/me') return authenticated ? route.fulfill({ json: admin }) : route.fulfill({ status: 401 });
        if (url.pathname === '/api/admin/users') return route.fulfill({ json: { items: [admin, account], hasMore: true } });
        return route.fulfill({ status: 404 });
      });
      await page.goto(`${origin}/admin/users`);
      const create = page.getByRole('link', { name: 'Создать пользователя' });
      await create.waitFor();
      await fits(page, create, width, height, 'Create action');
      const opener = page.getByRole('button', { name: /Отключить учётную запись/ });
      await opener.press('Enter');
      assert.equal(await page.getByRole('button', { name: 'Отмена' }).evaluate(node => node === globalThis.document.activeElement), true);
      await fits(page, page.getByRole('button', { name: 'Подтвердить отключение' }), width, height, 'Deactivation confirmation');
      await page.getByRole('button', { name: 'Отмена' }).press('Enter');
      assert.equal(await opener.evaluate(node => node === globalThis.document.activeElement), true);
      await create.click();
      await page.getByRole('heading', { name: 'Регистрация пользователя' }).waitFor();
      await fits(page, page.getByRole('button', { name: 'Создать пользователя' }), width, height, 'Registration submit');
      authenticated = false;
      await page.reload();
      const login = page.getByRole('heading', { name: 'Вход в систему' });
      await login.waitFor();
      const password = await page.getByLabel('Пароль').boundingBox();
      assert.ok(password && password.width <= 520, 'Login input is wider than a compact form');
      await fits(page, page.getByRole('button', { name: 'Войти' }), width, height, 'Login submit');
      log(`${width}×${height}: actions in viewport, confirmation focus restored, no horizontal overflow`);
    } finally { await page.close(); }
  }
} finally {
  await browser?.close();
  await server?.close();
  await rm(cacheDir, { recursive: true, force: true });
}
