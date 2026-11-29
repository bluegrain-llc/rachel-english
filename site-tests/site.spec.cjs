const { test, expect } = require('@playwright/test');
const release = require('../dist/site/release.json');

for (const width of [320, 390, 768, 1440]) {
  test(`standalone app website at ${width}px`, async ({ page }, testInfo) => {
    await page.setViewportSize({ width, height: 1000 });
    const broken = [];
    page.on('response', response => {
      if (response.status() >= 400) broken.push(response.url());
    });
    await page.goto('/');
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Make room for a little English');
    await expect(page.getByRole('link', { name: 'Download signed APK' })).toHaveAttribute('href', release.apk.url);
    await expect(page.getByText('Version ' + release.versionName, { exact: false }).first()).toBeVisible();
    await expect(page.locator('script')).toHaveCount(0);
    await expect(page.locator('.phone img')).toHaveCount(7);
    const sectionOrder = await page.locator('main > section').evaluateAll(sections => sections.map(section => section.id || section.classList[0]));
    expect(sectionOrder.indexOf('showcase')).toBeLessThan(sectionOrder.indexOf('features'));
    expect(sectionOrder.indexOf('configuration')).toBeLessThan(sectionOrder.indexOf('features'));
    for (const name of ['courses', 'course', 'practice', 'quiz']) {
      await expect(page.locator(`#showcase img[src="showcase-${name}.png"]`)).toHaveCount(1);
    }
    await page.getByRole('link', { name: 'Configuration', exact: true }).click();
    await expect(page).toHaveURL(/#configuration$/);
    await expect(page.getByRole('heading', { name: 'Choose how courses save' })).toBeVisible();
    await expect(page.locator('#configuration .phone img')).toHaveCount(2);
    for (const screenshot of await page.locator('.phone img').all()) {
      await screenshot.scrollIntoViewIfNeeded();
      await expect.poll(() => screenshot.evaluate(img => img.complete && img.naturalWidth > 0)).toBe(true);
      await expect(screenshot).toHaveAttribute('alt', /.+/);
    }
    await page.getByText('What works offline?', { exact: true }).click();
    await expect(page.getByText('Your imported course list and lesson outlines', { exact: false })).toBeVisible();
    await page.getByText('Privacy and your account', { exact: true }).click();
    await expect(page.getByText('This download site has no analytics', { exact: false })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    expect(broken).toEqual([]);
    if ([390, 1440].includes(width)) {
      await page.evaluate(() => window.scrollTo(0, 0));
      await page.screenshot({ path: testInfo.outputPath('site-preview.png'), fullPage: true });
    }
  });
}
