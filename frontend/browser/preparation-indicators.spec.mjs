import { test, expect } from './browser-test.mjs';
import { installSyntheticApi, planPath, planId, taskId, assignmentId } from './synthetic-api.mjs';

// Compare painted properties, not class names, wording or one fixed palette.
const paint = element => {
  const style = getComputedStyle(element);
  return Object.fromEntries(['backgroundColor', 'color', 'borderTopColor', 'borderTopWidth',
    'fontWeight', 'outlineStyle', 'boxShadow', 'opacity'].map(key => [key, style[key]]));
};

for (const pendingReservation of [false, true]) {
  test(`TC-07-5 isolated participant confirmation and coordinator reread${pendingReservation ? ' retain pollen prerequisite' : ''}`, async ({ page, browser }) => {
    const assignmentState = { confirmed: false };
    const coordinator = await installSyntheticApi(page, 'TALENT_COORDINATOR', {
      status: 'APPROVED', prerequisites: 'eligible', assignmentState, pendingReservation,
      sessionActorId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
    });
    const participantContext = await browser.newContext(test.info().project.use);
    try {
      const participant = await participantContext.newPage();
      const participantErrors = [];
      participant.on('pageerror', error => participantErrors.push(error.message));
      const api = await installSyntheticApi(participant, 'FAIRY_PARTICIPANT', {
        status: 'APPROVED', prerequisites: 'eligible', assignmentState, pendingReservation
      });
      await page.goto(`${planPath}/preparation`);
      const ready = page.getByRole('button', { name: 'Подтвердить готовность', exact: true });
      const blocker = page.getByRole('alert').filter({ hasText: `assignment:${taskId}` });
      await expect(blocker.getByText(`assignment:${taskId}`, { exact: true })).toBeVisible();
      // This is the actual server message, not a clearer invented translation.
      await expect(blocker).toContainText('readiness requirement is not satisfied');
      await expect(ready).toBeDisabled();
      expect(coordinator.writes).toEqual([]);

      await participant.goto(`${planPath}/tasks`);
      const row = participant.getByRole('row').filter({ hasText: 'Подготовить северную поляну' });
      await expect(row).toContainText('PROPOSED');
      await row.getByRole('button', { name: `Подтвердить моё участие ${assignmentId}`, exact: true }).click();
      await expect(participant.getByRole('status')).toHaveText('Участие подтверждено');
      await expect(row).toContainText('CONFIRMED');
      await expect(row).toContainText('Подтверждено: 2027-03-01T12:00:00Z');
      expect(api.writes).toEqual([{ path: `/tasks/${taskId}/assignments/${assignmentId}/confirm`,
        body: null, csrf: 'synthetic-csrf' }]);
      // The coordinator must explicitly reread; isolated UI state is not pushed.
      await expect(blocker).toBeVisible();
      await expect(ready).toBeDisabled();
      const reread = page.waitForResponse(response => response.url().endsWith(`/api${planPath}/readiness`));
      await page.getByRole('button', { name: 'Проверить готовность', exact: true }).click();
      const result = await (await reread).json();
      expect(result.errors).not.toHaveProperty(`assignment:${taskId}`);
      await expect(blocker).toHaveCount(0);
      if (pendingReservation) {
        expect(result).toEqual({ ready: false, errors: { 'pollen-confirmed': ['readiness requirement is not satisfied'] } });
        await expect(page.getByRole('alert')).toContainText('pollen-confirmed');
        await expect(ready).toBeDisabled();
      } else {
        expect(result).toEqual({ ready: true, errors: {} });
        await expect(page.getByText('Готовность подтверждена сервером.', { exact: true })).toBeVisible();
        await expect(ready).toBeEnabled();
        await ready.click({ trial: true });
        await page.reload();
        await expect(ready).toBeEnabled();
      }
      expect(coordinator.writes).toEqual([]);
      expect(participantErrors).toEqual([]);
    } finally { await participantContext.close(); }
  });
}

test('UR-03 ordinary, error and blocked preparation states have distinct painted feedback', async ({ page }) => {
  const assignmentState = { confirmed: false };
  await installSyntheticApi(page, 'TALENT_COORDINATOR', {
    status: 'APPROVED', prerequisites: 'eligible', assignmentState
  });
  await page.goto(`${planPath}/preparation`);
  const ordinary = page.getByText('Статус плана: APPROVED', { exact: true });
  const error = page.getByRole('alert').filter({ hasText: `assignment:${taskId}` });
  const blocked = page.getByText('Переход заблокирован до подтверждения всех условий сервером.', { exact: true });
  for (const locator of [ordinary, error, blocked]) await expect(locator).toBeVisible();
  const paints = await Promise.all([ordinary, error, blocked].map(locator => locator.evaluate(paint)));
  expect(paints[0]).not.toEqual(paints[1]);
  expect(paints[0]).not.toEqual(paints[2]);
  expect(paints[1]).not.toEqual(paints[2]);
  const ready = page.getByRole('button', { name: 'Подтвердить готовность', exact: true });
  await expect(ready).toBeDisabled();
  const disabledPaint = await ready.evaluate(paint);
  assignmentState.confirmed = true;
  await page.getByRole('button', { name: 'Проверить готовность', exact: true }).click();
  await expect(ready).toBeEnabled();
  await expect(blocked).toHaveCount(0);
  await expect(error).toHaveCount(0);
  expect(await ready.evaluate(paint)).not.toEqual(disabledPaint);
});

for (const [actualGrams, thresholds] of [[79.999, []], [80, ['80']], [100, ['80', '100']], [100.001, ['80', '100', 'OVER_100']]]) {
  test(`UR-03 pollen ${actualGrams}% shows usage-derived indicator independently of inbox text`, async ({ page }) => {
    const api = await installSyntheticApi(page, 'POLLEN_GUARDIAN', {
      prerequisites: 'eligible', pollenActualGrams: actualGrams
    });
    const notifications = page.waitForResponse(response => new URL(response.url()).pathname === '/api/notifications');
    await page.goto('/');
    expect((await (await notifications).json()).map(item => item.eventType)).toEqual(thresholds.map(key => `POLLEN_${key}`));
    const inbox = page.getByRole('region', { name: 'Уведомления', exact: true });
    if (!thresholds.length) await expect(inbox.getByText('Уведомлений пока нет.', { exact: true })).toBeVisible();
    else {
      await expect(inbox.getByRole('listitem')).toHaveCount(thresholds.length);
      for (const item of await inbox.getByRole('listitem').all()) {
        await expect(item).toContainText(`Расход пыльцы: ${actualGrams} / 100 g`);
        await expect(item.locator('time')).toHaveAttribute('datetime', '2027-03-01T12:00:00Z');
        await expect(item.getByRole('link')).toHaveAttribute('href', planPath);
      }
    }
    await page.goto(`${planPath}/pollen`);
    const usage = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Фактический расход', exact: true }) });
    await expect(usage.getByText(`Расход: ${actualGrams} / 100 г · synthetic-v1`, { exact: true })).toBeVisible();
    // Notification messages cannot prove that the pollen page derives an indicator.
    // No invented server percentage/indicator fields are supplied by the fixture.
    const ordinary = usage.getByText(`Расход: ${actualGrams} / 100 г · synthetic-v1`, { exact: true });
    if (!thresholds.length) {
      await expect(usage.getByText(/80\s*%|100\s*%|свыше|превыш/i)).toHaveCount(0);
      await expect(usage.getByRole('alert')).toHaveCount(0);
    }
    for (const threshold of thresholds) {
      const label = threshold === 'OVER_100' ? /свыше\s*100\s*%|превыш|OVER_100/i : new RegExp(`${threshold}\\s*%`);
      const indicator = usage.getByText(label).first();
      await expect.soft(indicator, `Usage-derived ${threshold} indicator must be visible outside the inbox`).toBeVisible({ timeout: 1500 });
      if (await indicator.count() === 1) {
        expect(await indicator.evaluate(paint), 'Threshold indicator must differ visually from ordinary usage text')
          .not.toEqual(await ordinary.evaluate(paint));
      }
    }
    expect(api.writes).toEqual([]);
    expect(api.fixtures.plan.id).toBe(planId);
  });
}
