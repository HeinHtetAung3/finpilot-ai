import { expect, test } from '@playwright/test';

import { startDemo } from './helpers';

/**
 * Laptop layout: at 1024 px wide, next to the full sidebar, the list tables show every column without scrolling
 * sideways inside their box; and a new page always opens at its top.
 */
test.use({ viewport: { width: 1024, height: 768 } });

const TABLE_PAGES = [
  '/app/tasks',
  '/app/suppliers',
  '/app/purchase-orders',
  '/app/goods-receipts',
  '/app/invoices',
  '/app/exceptions',
  '/app/approvals',
];

test('the list tables fit a 1024 px screen next to the sidebar', async ({ page }) => {
  await startDemo(page);

  for (const path of TABLE_PAGES) {
    await page.goto(path);
    const table = page.getByRole('main').getByRole('table').first();
    await expect(table.locator('tbody tr').first()).toBeVisible();
    const hidden = await table.evaluate((t) => {
      const box = t.parentElement as HTMLElement;
      return box.scrollWidth - box.clientWidth;
    });
    expect(hidden, `${path}: ${hidden}px of the table are hidden`).toBeLessThanOrEqual(1);
  }
});

test('a new page opens at its top, also after starting the demo', async ({ page }) => {
  await page.goto('/');
  const start = page.getByRole('button', { name: 'Try Interactive Demo' });
  await page.evaluate(() => window.scrollTo(0, 300));
  expect(await page.evaluate(() => window.scrollY)).toBeGreaterThan(0);
  await start.click();
  await expect(page).toHaveURL(/\/app$/);
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
  // The dashboard opens with its heading in view, not where the landing page was scrolled to.
  expect(await page.evaluate(() => window.scrollY)).toBe(0);

  await page.evaluate(() => window.scrollTo(0, 400));
  expect(await page.evaluate(() => window.scrollY)).toBeGreaterThan(0);
  await page
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Suppliers' })
    .click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Suppliers');
  expect(await page.evaluate(() => window.scrollY)).toBe(0);
});
