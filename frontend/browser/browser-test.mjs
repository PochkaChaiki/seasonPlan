import { test as base, expect } from '@playwright/test';

// Collect browser errors for every route, not only layout checks.
export const test = base.extend({
  browserEvidence: [async ({ page, browser }, use, info) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await use();
    await info.attach('browser-environment', { contentType: 'application/json', body: JSON.stringify({
      version: browser.version(), project: info.project.name,
      dimensions: await page.evaluate(() => ({ innerWidth, innerHeight, devicePixelRatio,
        screenWidth: screen.width, screenHeight: screen.height, scale: visualViewport.scale })),
      javascriptErrors: errors
    }, null, 2) });
    expect(errors).toEqual([]);
  }, { auto: true }]
});
export { expect };
